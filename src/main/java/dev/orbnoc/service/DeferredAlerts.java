package dev.orbnoc.service;

import dev.orbnoc.domain.Device;
import dev.orbnoc.domain.Event;
import dev.orbnoc.repo.DeviceRepository;
import dev.orbnoc.repo.EventRepository;
import dev.orbnoc.repo.EventRepository.Deferred;
import dev.orbnoc.repo.ReminderRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Quedas cujo alerta foi silenciado (manutenção ou pai offline). Se o dispositivo continuar fora
 * depois que o motivo do silêncio acabar, um novo alerta é gerado. Há uma carência para o host (ou o
 * filho de um pai que voltou) ter a chance de responder antes.
 */
@Component
public class DeferredAlerts {

    static final Duration MIN_GRACE = Duration.ofSeconds(60);
    static final String MESSAGE = "Host continua sem responder após o fim do silenciamento.";

    private final EventRepository events;
    private final DeviceRepository devices;
    private final EventService eventService;
    private final MaintenanceService maintenance;
    private final RealtimeHub hub;
    private final TransactionTemplate tx;
    private final ReminderRepository reminders;

    public DeferredAlerts(
            EventRepository events,
            DeviceRepository devices,
            EventService eventService,
            MaintenanceService maintenance,
            RealtimeHub hub,
            TransactionTemplate tx,
            ReminderRepository reminders) {
        this.events = events;
        this.devices = devices;
        this.eventService = eventService;
        this.maintenance = maintenance;
        this.hub = hub;
        this.tx = tx;
        this.reminders = reminders;
    }

    public void release(Instant now) {
        for (Deferred pending : events.findDeferred()) {
            Device device = devices.findByIdInOrderByIdAsc(List.of(pending.deviceId())).stream()
                    .findFirst()
                    .orElse(null);
            if (device == null || !"offline".equals(device.getStatus())) {
                events.clearDeferred(pending.deviceId());
            } else if (silenced(device, now)) {
                if (pending.clearSince() != null) events.setDeferredClearSince(pending.deviceId(), null);
            } else if (pending.clearSince() == null) {
                events.setDeferredClearSince(pending.deviceId(), now);
            } else if (stillDown(device, pending.clearSince(), now)) {
                Event event = tx.execute(status -> {
                    events.clearDeferred(pending.deviceId());
                    return eventService.record(pending.userId(), pending.deviceId(), "offline", "error", MESSAGE);
                });
                hub.publishEvent(event);
            }
        }
    }

    /** Um lembrete por incidente; se o dispositivo estiver silenciado, fica para depois. */
    public void remind(Instant now) {
        for (ReminderRepository.Due due : reminders.due(now)) {
            Device device = devices.findByIdInOrderByIdAsc(List.of(due.deviceId())).stream()
                    .findFirst()
                    .orElse(null);
            if (device == null || silenced(device, now)) continue;
            Event event = tx.execute(status -> {
                reminders.markReminded(due.incidentId());
                return eventService.recordFor(
                        due.channel(), due.userId(), due.deviceId(), "error",
                        "Lembrete: ainda offline após " + due.afterMinutes() + " min.");
            });
            hub.publishEvent(event);
        }
    }

    private boolean silenced(Device device, Instant now) {
        return MaintenanceService.inMaintenance(device, maintenance.rules(device.getUserId()), now)
                || (device.getParentId() != null && devices.hasOfflineAncestor(device.getId()));
    }

    /** Passou a carência e houve ao menos uma checagem depois que o silêncio acabou. */
    private static boolean stillDown(Device device, Instant clearSince, Instant now) {
        Duration grace = Duration.ofSeconds(3L * device.getIntervalSeconds());
        if (grace.compareTo(MIN_GRACE) < 0) grace = MIN_GRACE;
        return !now.isBefore(clearSince.plus(grace))
                && device.getLastCheck() != null
                && device.getLastCheck().isAfter(clearSince);
    }
}
