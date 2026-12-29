package dev.orbnoc.service;

import dev.orbnoc.config.SmtpProperties;
import dev.orbnoc.core.EmailDigest;
import dev.orbnoc.core.RateLimiter;
import dev.orbnoc.domain.NotificationChannel;
import dev.orbnoc.repo.EmailOutboxRepository;
import dev.orbnoc.repo.NotificationChannelRepository;
import dev.orbnoc.web.api.Dto;
import dev.orbnoc.web.api.Validate;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

/**
 * Alertas por e-mail. O administrador configura o SMTP; cada usuário informa só o destinatário.
 * Os eventos entram numa fila no banco e saem agrupados: o primeiro aviso espera
 * {@link #GATHER_SECONDS} para juntar os que chegam com ele, e cada usuário recebe no máximo um e-mail
 * a cada {@code SMTP_DIGEST_SECONDS}. Uma queda em massa vira poucas mensagens, não centenas.
 */
@Service
public class EmailService {

    public static final String KIND = "email";
    static final int GATHER_SECONDS = 30;
    static final int MAX_PER_MESSAGE = 1000;
    static final Duration MAX_AGE = Duration.ofHours(24);
    /** Mensagens de teste por usuário por hora. */
    static final int TESTS_PER_HOUR = 5;

    private static final Logger log = LoggerFactory.getLogger(EmailService.class);

    private final NotificationChannelRepository channels;
    private final EmailOutboxRepository outbox;
    private final SmtpProperties smtp;
    private final RateLimiter limiter;
    private final MeterRegistry meters;
    private final JavaMailSenderImpl sender;
    private ScheduledExecutorService scheduler;

    public EmailService(
            NotificationChannelRepository channels,
            EmailOutboxRepository outbox,
            SmtpProperties smtp,
            RateLimiter limiter,
            MeterRegistry meters) {
        this.channels = channels;
        this.outbox = outbox;
        this.smtp = smtp;
        this.limiter = limiter;
        this.meters = meters;
        this.sender = smtp.configured() ? sender(smtp) : null;
    }

    private static JavaMailSenderImpl sender(SmtpProperties smtp) {
        JavaMailSenderImpl s = new JavaMailSenderImpl();
        s.setHost(smtp.host().strip());
        s.setPort(smtp.port());
        s.setDefaultEncoding("UTF-8");
        boolean auth = smtp.username() != null && !smtp.username().isBlank();
        if (auth) {
            s.setUsername(smtp.username());
            s.setPassword(smtp.password());
        }
        Properties p = s.getJavaMailProperties();
        p.put("mail.smtp.auth", String.valueOf(auth));
        if ("ssl".equals(smtp.security())) {
            p.put("mail.smtp.ssl.enable", "true");
        } else {
            p.put("mail.smtp.starttls.enable", "true");
            p.put("mail.smtp.starttls.required", "true");
        }
        p.put("mail.smtp.ssl.checkserveridentity", "true");
        p.put("mail.smtp.connectiontimeout", "10000");
        p.put("mail.smtp.timeout", "10000");
        p.put("mail.smtp.writetimeout", "10000");
        return s;
    }

    // ---- configuração do usuário ---------------------------------------------------------------

    public Dto.EmailOut get(Long userId) {
        return view(channels.findByUserIdAndKind(userId, KIND).orElse(null), null, null);
    }

    public Dto.EmailOut save(Long userId, Dto.EmailIn in) {
        Validate.require(in.enabled() != null, "Informe se as notificações estão ativas");
        String recipient = in.recipient() == null || in.recipient().isBlank() ? null : Validate.email(in.recipient());
        if (recipient != null) {
            Validate.require(recipient.chars().noneMatch(c -> ",;<>\"".indexOf(c) >= 0), "Informe um único endereço");
        }
        NotificationChannel ch = channels.findByUserIdAndKind(userId, KIND).orElseGet(() -> {
            NotificationChannel n = new NotificationChannel();
            n.setUserId(userId);
            n.setKind(KIND);
            return n;
        });
        if (recipient != null) ch.setTarget(recipient);
        Validate.require(!in.enabled() || sender != null, "O administrador ainda não configurou o servidor de e-mail (SMTP)");
        Validate.require(!in.enabled() || ch.getTarget() != null, "Informe o e-mail de destino para ativar");
        ch.setEnabled(in.enabled());
        ch.setUpdatedAt(Instant.now());
        channels.save(ch);
        if (!ch.isEnabled()) {
            outbox.removeAll(userId);
            return view(ch, null, null);
        }
        String error = sendTest(userId, ch.getTarget());
        return view(ch, error == null, error);
    }

    public void delete(Long userId) {
        channels.findByUserIdAndKind(userId, KIND).ifPresent(channels::delete);
        outbox.removeAll(userId);
    }

    /** Envia a mensagem de teste; devolve {@code null} se saiu ou o motivo da falha. */
    private String sendTest(Long userId, String to) {
        if (limiter.hit("email-test:" + userId, 3600) > TESTS_PER_HOUR) {
            return "limite de testes atingido; tente novamente em uma hora";
        }
        return send(to, "OrbNOC: mensagem de teste", "As notificações por e-mail do OrbNOC foram configuradas.")
                ? null
                : "o servidor de e-mail recusou o envio ou está inacessível (veja o log)";
    }

    // ---- entrega ---------------------------------------------------------------------------------

    boolean isEnabled(Long userId) {
        return sender != null
                && channels.findByUserIdAndKind(userId, KIND)
                        .map(c -> c.isEnabled() && c.getTarget() != null)
                        .orElse(false);
    }

    void enqueue(Long userId, Long eventId) {
        outbox.add(userId, eventId);
    }

    /** Envia os resumos vencidos. Seguro com várias réplicas. */
    void flushDue(Instant now) {
        if (sender == null) return;
        outbox.removeOlderThan(now.minus(MAX_AGE));
        for (Long userId : outbox.usersWaitingSince(now.minusSeconds(GATHER_SECONDS))) {
            try {
                flush(userId, now);
            } catch (RuntimeException e) {
                log.warn("Falha ao montar o e-mail do usuário {}: {}", userId, e.getClass().getSimpleName());
            }
        }
    }

    private void flush(Long userId, Instant now) {
        NotificationChannel ch = channels.findByUserIdAndKind(userId, KIND).orElse(null);
        if (ch == null || !ch.isEnabled() || ch.getTarget() == null) {
            outbox.removeAll(userId);
            return;
        }
        if (!outbox.claimSlot(userId, now, now.minusSeconds(smtp.digestSeconds()))) return;
        List<EmailOutboxRepository.Pending> pending = outbox.pending(userId, MAX_PER_MESSAGE);
        if (pending.isEmpty()) return;
        List<EmailDigest.Item> items = pending.stream()
                .map(p -> new EmailDigest.Item(p.kind(), p.device(), p.host(), p.message(), p.at()))
                .toList();
        boolean sent = send(ch.getTarget(), EmailDigest.subject(items), EmailDigest.body(items));
        meters.counter("orbnoc.email.notifications", "outcome", sent ? "ok" : "failed").increment();
        // Falha mantém a fila: nova tentativa no próximo intervalo (descartada após 24 h).
        if (sent) outbox.remove(pending.stream().map(EmailOutboxRepository.Pending::eventId).toList());
    }

    private boolean send(String to, String subject, String text) {
        try {
            MimeMessage message = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, false, "UTF-8");
            helper.setFrom(smtp.from().strip());
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(text, false);
            sender.send(message);
            return true;
        } catch (MessagingException | MailException e) {
            log.warn("Falha no envio de e-mail: {}", e.getClass().getSimpleName());
            return false;
        }
    }

    @EventListener(ApplicationReadyEvent.class)
    void start() {
        if (sender == null) return;
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "orbnoc-email");
            t.setDaemon(true);
            return t;
        });
        scheduler.scheduleWithFixedDelay(() -> {
            try {
                flushDue(Instant.now());
            } catch (RuntimeException e) {
                log.warn("Falha no envio dos resumos por e-mail: {}", e.getClass().getSimpleName());
            }
        }, 10, 10, TimeUnit.SECONDS);
    }

    @PreDestroy
    void stop() {
        if (scheduler != null) scheduler.shutdownNow();
    }

    private Dto.EmailOut view(NotificationChannel ch, Boolean testSent, String testError) {
        return new Dto.EmailOut(
                sender != null,
                ch != null && ch.isEnabled(),
                ch == null ? null : ch.getTarget(),
                testSent,
                testError);
    }
}
