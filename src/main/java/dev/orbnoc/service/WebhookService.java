package dev.orbnoc.service;

import dev.orbnoc.config.OrbNocProperties;
import dev.orbnoc.core.HostRejectedException;
import dev.orbnoc.core.SecretBox;
import dev.orbnoc.domain.Device;
import dev.orbnoc.domain.Event;
import dev.orbnoc.domain.NotificationChannel;
import dev.orbnoc.repo.NotificationChannelRepository;
import dev.orbnoc.web.api.Dto;
import dev.orbnoc.web.api.Validate;
import io.micrometer.core.instrument.MeterRegistry;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

/**
 * Notificação por webhook (Slack, Discord ou JSON genérico) além do Telegram. A URL costuma carregar
 * o segredo do canal, então fica cifrada no banco ({@link SecretBox}) e nunca volta nas respostas nem
 * vai para o log. O destino passa pela mesma política de alvos dos monitores (nada de metadados de nuvem,
 * loopback etc.) e redirecionamentos não são seguidos.
 */
@Service
public class WebhookService {

    public static final String KIND = "webhook";
    public static final Set<String> FLAVORS = Set.of("slack", "discord", "generic");

    public record SendResult(boolean ok, String error) {}

    /** Webhook ativo de um usuário, já decifrado. A URL é segredo: o {@code toString} não a mostra. */
    public record Config(String url, String flavor) {
        @Override
        public String toString() {
            return "Config[flavor=" + flavor + "]";
        }
    }

    private static final Logger log = LoggerFactory.getLogger(WebhookService.class);

    private final NotificationChannelRepository channels;
    private final SecretBox secretBox;
    private final TargetPolicy policy;
    private final ObjectMapper mapper;
    private final MeterRegistry meters;
    private final TransactionTemplate tx;
    private final int attempts;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    public WebhookService(
            NotificationChannelRepository channels,
            SecretBox secretBox,
            TargetPolicy policy,
            ObjectMapper mapper,
            MeterRegistry meters,
            TransactionTemplate tx,
            OrbNocProperties props) {
        this.channels = channels;
        this.secretBox = secretBox;
        this.policy = policy;
        this.mapper = mapper;
        this.meters = meters;
        this.tx = tx;
        this.attempts = props.notificationAttempts();
    }

    // ---- configuração ----------------------------------------------------------------------------------

    public Dto.WebhookOut get(Long userId) {
        return view(channels.findByUserIdAndKind(userId, KIND).orElse(null), null, null);
    }

    public Dto.WebhookOut save(Long userId, Dto.WebhookIn in) {
        Validate.require(in.enabled() != null, "Informe se as notificações estão ativas");
        String url = in.url() == null || in.url().isBlank() ? null : in.url().strip();
        String flavor = in.flavor() == null || in.flavor().isBlank() ? null : in.flavor().strip().toLowerCase();
        if (flavor != null) Validate.require(FLAVORS.contains(flavor), "Formato: slack, discord ou generic");
        if (url != null) validateUrl(userId, url);

        NotificationChannel ch = tx.execute(status -> {
            NotificationChannel c = channels.findByUserIdAndKind(userId, KIND).orElseGet(() -> {
                NotificationChannel n = new NotificationChannel();
                n.setUserId(userId);
                n.setKind(KIND);
                return n;
            });
            if (url != null) c.setSecretEncrypted(secretBox.encrypt(url));
            if (flavor != null) c.setTarget(flavor);
            if (c.getTarget() == null) c.setTarget("generic");
            Validate.require(!in.enabled() || c.getSecretEncrypted() != null, "Informe a URL do webhook para ativar");
            c.setEnabled(in.enabled());
            c.setUpdatedAt(Instant.now());
            return channels.save(c);
        });

        if (!ch.isEnabled()) return view(ch, null, null);
        SendResult result = sendTest(userId, ch);
        return view(ch, result.ok(), result.error());
    }

    public void delete(Long userId) {
        tx.executeWithoutResult(status -> channels.findByUserIdAndKind(userId, KIND).ifPresent(channels::delete));
    }

    private void validateUrl(Long userId, String url) {
        Validate.require(url.length() <= 500, "URL: máximo de 500 caracteres");
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException e) {
            throw dev.orbnoc.web.api.ApiException.unprocessable("URL do webhook inválida");
        }
        String scheme = uri.getScheme();
        Validate.require("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme), "A URL precisa começar com https://");
        Validate.require(uri.getHost() != null && uri.getUserInfo() == null, "URL do webhook inválida");
        try {
            policy.resolveForUser(uri.getHost(), userId);
        } catch (HostRejectedException e) {
            throw dev.orbnoc.web.api.ApiException.unprocessable(e.getMessage());
        }
    }

    // ---- envio -----------------------------------------------------------------------------------------

    private SendResult sendTest(Long userId, NotificationChannel ch) {
        String url = secretBox.decrypt(ch.getSecretEncrypted());
        if (url == null) return new SendResult(false, "não foi possível ler a configuração salva");
        return send(userId, url, ch.getTarget(), body(ch.getTarget(), "✅ OrbNOC: webhook configurado com sucesso.", null, null));
    }

    /** Webhook ativo do usuário, ou {@code null} se ausente, desligado ou ilegível (chave trocada). */
    Config loadConfig(Long userId) {
        NotificationChannel ch = channels.findByUserIdAndKind(userId, KIND).orElse(null);
        if (ch == null || !ch.isEnabled() || ch.getSecretEncrypted() == null) return null;
        String url = secretBox.decrypt(ch.getSecretEncrypted());
        if (url == null) {
            meters.counter("orbnoc.webhook.notifications", "outcome", "undecryptable").increment();
            return null;
        }
        return new Config(url, ch.getTarget() == null ? "generic" : ch.getTarget());
    }

    /**
     * Entrega o evento com novas tentativas (1 s, 2 s, ...); bloqueia a thread que chama. Nunca lança:
     * falhas viram log e métrica. Se a thread for interrompida, a tentativa é abandonada e a flag de
     * interrupção fica ligada, para quem chamou saber que a entrega não terminou.
     */
    void deliver(Long userId, Config config, Device device, Event event) {
        try {
            String json = body(config.flavor(), text(device, event), device, event);
            SendResult result = new SendResult(false, "não enviado");
            for (int attempt = 1; attempt <= attempts; attempt++) {
                result = send(userId, config.url(), config.flavor(), json);
                if (result.ok()) break;
                if (attempt < attempts) Thread.sleep(1000L * attempt);
            }
            meters.counter("orbnoc.webhook.notifications", "outcome", result.ok() ? "ok" : "failed").increment();
            if (!result.ok()) log.warn("Webhook do usuário {} não entregue: {}", userId, result.error());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            log.warn("Falha ao enviar webhook do usuário {}: {}", userId, e.getClass().getSimpleName());
        }
    }

    SendResult send(Long userId, String url, String flavor, String json) {
        try {
            URI uri = URI.create(url);
            policy.resolveForUser(uri.getHost(), userId); // revalida no envio (o DNS pode ter mudado)
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json))
                    .build();
            HttpResponse<Void> response = http.send(request, HttpResponse.BodyHandlers.discarding());
            int code = response.statusCode();
            return code >= 200 && code < 300 ? new SendResult(true, null) : new SendResult(false, "o destino respondeu HTTP " + code);
        } catch (HostRejectedException e) {
            return new SendResult(false, e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new SendResult(false, "envio interrompido");
        } catch (IOException | IllegalArgumentException e) {
            return new SendResult(false, "não foi possível falar com o destino");
        }
    }

    // ---- formatação ------------------------------------------------------------------------------------

    static String text(Device device, Event event) {
        return title(event.getKind()) + " — " + device.getName() + "\nHost: " + device.getIp() + "\n" + event.getMessage();
    }

    static String title(String kind) {
        return switch (kind) {
            case "offline" -> "🔴 OFFLINE";
            case "recovered" -> "🟢 RECUPERADO";
            case "sla_breach" -> "🟡 LATÊNCIA ALTA";
            case "sla_recovered" -> "🔵 LATÊNCIA NORMALIZADA";
            case "cert_expiring" -> "🟠 CERTIFICADO A VENCER";
            case "cert_renewed" -> "🔐 CERTIFICADO RENOVADO";
            default -> "ℹ️ AVISO";
        };
    }

    /** Corpo JSON conforme o destino: Slack usa {@code text}, Discord {@code content}, o genérico leva os dados estruturados. */
    String body(String flavor, String text, Device device, Event event) {
        Map<String, Object> payload = new LinkedHashMap<>();
        switch (flavor == null ? "generic" : flavor) {
            case "slack" -> payload.put("text", text);
            case "discord" -> payload.put("content", text.length() > 1900 ? text.substring(0, 1900) : text);
            default -> {
                payload.put("source", "orbnoc");
                payload.put("text", text);
                if (event != null && device != null) {
                    payload.put("kind", event.getKind());
                    payload.put("severity", event.getSeverity());
                    payload.put("message", event.getMessage());
                    Map<String, Object> d = new LinkedHashMap<>();
                    d.put("id", device.getId());
                    d.put("name", device.getName());
                    d.put("host", device.getIp());
                    d.put("check_type", device.getCheckType());
                    d.put("status", device.getStatus());
                    d.put("group", device.getGroupName());
                    payload.put("device", d);
                    payload.put("timestamp", Instant.now().toString());
                }
            }
        }
        try {
            return mapper.writeValueAsString(payload);
        } catch (JacksonException e) {
            throw new IllegalStateException("não foi possível montar o webhook", e);
        }
    }

    private static Dto.WebhookOut view(NotificationChannel ch, Boolean testSent, String testError) {
        if (ch == null) return new Dto.WebhookOut(false, "generic", false, testSent, testError);
        return new Dto.WebhookOut(
                ch.isEnabled(), ch.getTarget() == null ? "generic" : ch.getTarget(), ch.getSecretEncrypted() != null,
                testSent, testError);
    }
}
