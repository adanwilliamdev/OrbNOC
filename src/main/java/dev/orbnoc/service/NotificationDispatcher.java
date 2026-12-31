package dev.orbnoc.service;

import dev.orbnoc.domain.Device;
import dev.orbnoc.domain.Event;
import dev.orbnoc.repo.DeviceRepository;
import dev.orbnoc.repo.EventRepository;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Entrega as notificações dos eventos (Telegram, webhook e e-mail) a partir da fila gravada no banco
 * ({@code events.notify_pending}), em vez de enviar direto da memória logo após o commit.
 *
 * <p>Por que: antes, se o processo caísse entre gravar o evento e enviar o alerta, o alerta se
 * perdia, e as novas tentativas também só existiam em memória. Agora o evento e a intenção de
 * notificar são gravados na mesma transação ({@link EventService#record}); este componente reserva
 * lotes da fila ({@link EventRepository#claimPendingNotifications}), entrega e só então marca como
 * concluído. Se o processo cair no meio, a reserva vence sozinha e o evento é entregue de novo:
 * a garantia é "pelo menos uma vez", então, nesse caso raro, o mesmo alerta pode chegar duplicado.
 *
 * <p>Também resolve consultas repetidas: o destino do Telegram e o webhook de cada usuário são
 * carregados uma vez por lote, não uma vez por evento. Eventos de dispositivos em manutenção ou
 * cujo "pai" na topologia já está offline continuam registrados, mas não notificam.
 *
 * <p>Uma falha definitiva de entrega (após {@code NOTIFICATION_ATTEMPTS} tentativas) encerra o evento
 * e vira log e métrica; reenviar para sempre um destino quebrado só atrasaria os demais alertas.
 */
@Component
public class NotificationDispatcher {

    private static final Logger log = LoggerFactory.getLogger(NotificationDispatcher.class);

    static final int BATCH_SIZE = 50;
    /** Folga para as tentativas e esperas de um evento (Telegram e depois webhook) terminarem. */
    static final int LEASE_SECONDS = 300;
    /** Evento pendente há mais que isto (ex.: sistema parado por dias) não vale mais a notificação. */
    static final Duration MAX_AGE = Duration.ofHours(24);

    private final EventRepository events;
    private final DeviceRepository devices;
    private final Notifier notifier;
    private final WebhookService webhooks;
    private final EmailService emails;
    private final MaintenanceService maintenance;
    private final MeterRegistry meters;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private final AtomicBoolean draining = new AtomicBoolean(false);
    private final AtomicBoolean rerun = new AtomicBoolean(false);

    public NotificationDispatcher(
            EventRepository events,
            DeviceRepository devices,
            Notifier notifier,
            WebhookService webhooks,
            EmailService emails,
            MaintenanceService maintenance,
            MeterRegistry meters) {
        this.events = events;
        this.devices = devices;
        this.notifier = notifier;
        this.webhooks = webhooks;
        this.emails = emails;
        this.maintenance = maintenance;
        this.meters = meters;
    }

    @PreDestroy
    void stop() {
        // Interrompe envios em andamento; os eventos não concluídos ficam na fila para a próxima subida.
        executor.shutdownNow();
    }

    /**
     * Pede o esvaziamento da fila em segundo plano; devolve na hora. Várias chamadas seguidas
     * viram, no máximo, uma execução em andamento mais uma repetição. Pode ser chamada de qualquer
     * réplica: a reserva no banco impede que duas entreguem o mesmo evento.
     */
    public void dispatchAsync() {
        rerun.set(true);
        if (!draining.compareAndSet(false, true)) return;
        try {
            executor.execute(this::drain);
        } catch (RuntimeException e) { // executor encerrado
            draining.set(false);
        }
    }

    private void drain() {
        try {
            while (rerun.getAndSet(false)) {
                while (dispatchBatch(Instant.now()) > 0) {
                    // segue até a fila esvaziar
                }
            }
        } catch (RuntimeException e) {
            // O que ficou reservado volta sozinho quando a reserva vence (ou no próximo tick do monitor).
            log.error("Falha ao entregar notificações", e);
        } finally {
            draining.set(false);
            if (rerun.get()) dispatchAsync(); // pedido que chegou entre o último laço e a liberação
        }
    }

    /** Reserva um lote, entrega e conclui cada evento. Devolve quantos eventos foram reservados. */
    int dispatchBatch(Instant now) {
        List<Long> ids = events.claimPendingNotifications(BATCH_SIZE, LEASE_SECONDS);
        if (ids.isEmpty()) return 0;

        List<Event> batch = events.findByIdInOrderByIdAsc(ids);
        List<Long> deviceIds = batch.stream()
                .map(Event::getDeviceId)
                .filter(id -> id != null)
                .distinct()
                .toList();
        Map<Long, Device> deviceById = new HashMap<>();
        for (Device device : devices.findByIdInOrderByIdAsc(deviceIds)) deviceById.put(device.getId(), device);

        Map<Long, Optional<Notifier.Target>> telegram = new HashMap<>();
        Map<Long, Optional<WebhookService.Config>> hooks = new HashMap<>();
        Map<Long, Optional<Boolean>> mail = new HashMap<>();
        Map<Long, List<MaintenanceService.Rule>> rules = new HashMap<>();
        List<Future<?>> sends = new ArrayList<>();

        for (Event event : batch) {
            Device device = event.getDeviceId() == null ? null : deviceById.get(event.getDeviceId());
            if (event.getCreatedAt().isBefore(now.minus(MAX_AGE))) {
                meters.counter("orbnoc.notifications", "outcome", "expired").increment();
                finish(event);
            } else if (device == null) {
                finish(event); // dispositivo removido (ou evento sem dispositivo): não há o que dizer
            } else if (suppressed(device, event, now, rules.computeIfAbsent(event.getUserId(), maintenance::rules))) {
                meters.counter("orbnoc.notifications", "outcome", "suppressed").increment();
                if ("offline".equals(event.getKind())) events.defer(event.getId()); // ver DeferredAlerts
                finish(event);
            } else {
                Long userId = event.getUserId();
                String only = event.getNotifyChannel();
                Notifier.Target target = only == null || only.equals("telegram")
                        ? cached(telegram, userId, id -> notifier.loadTarget(id, true))
                        : null;
                WebhookService.Config hook = only == null || only.equals("webhook")
                        ? cached(hooks, userId, webhooks::loadConfig)
                        : null;
                boolean email = (only == null || only.equals("email")) && cached(mail, userId, emails::isEnabled);
                if (email) emails.enqueue(userId, event.getId()); // grava antes de concluir o evento
                if (target == null && hook == null) {
                    finish(event);
                } else {
                    sends.add(executor.submit(() -> deliver(event, device, target, hook)));
                }
            }
        }
        for (Future<?> send : sends) {
            try {
                send.get();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (ExecutionException e) {
                log.warn("Falha inesperada na entrega de notificação: {}", e.getCause().getClass().getSimpleName());
            }
        }
        return ids.size();
    }

    private static <T> T cached(Map<Long, Optional<T>> cache, Long userId, Function<Long, T> loader) {
        return cache.computeIfAbsent(userId, id -> Optional.ofNullable(loader.apply(id))).orElse(null);
    }

    private void deliver(Event event, Device device, Notifier.Target target, WebhookService.Config hook) {
        try {
            if (target != null) notifier.sendWithRetry(target, Notifier.format(device, event));
            if (hook != null) webhooks.deliver(event.getUserId(), hook, device, event);
        } catch (RuntimeException e) {
            log.warn("Falha ao entregar a notificação do evento {}: {}", event.getId(), e.getClass().getSimpleName());
        }
        // Interrompido (desligamento): não conclui, para o evento ser entregue na próxima subida.
        if (!Thread.currentThread().isInterrupted()) finish(event);
    }

    private void finish(Event event) {
        try {
            events.markNotified(event.getId());
        } catch (RuntimeException e) {
            // A reserva vence e o evento volta (possível duplicata), mas não se perde.
            log.warn("Não foi possível concluir a notificação do evento {}: {}", event.getId(), e.getClass().getSimpleName());
        }
    }

    /**
     * Silencia a notificação (o evento continua registrado): dispositivo em manutenção, ou queda e
     * latência de um dispositivo cujo "pai" na topologia já está offline (o alerta do pai basta).
     */
    private boolean suppressed(Device device, Event event, Instant now, List<MaintenanceService.Rule> rules) {
        if (device.inMaintenance(now)) return true;
        // Janela recorrente: vale o instante em que o fato aconteceu, não o da entrega.
        if (MaintenanceService.inMaintenance(device, rules, event.getCreatedAt())) return true;
        boolean alertKind = "offline".equals(event.getKind()) || "sla_breach".equals(event.getKind());
        return alertKind && device.getParentId() != null && devices.hasOfflineAncestor(device.getId());
    }
}
