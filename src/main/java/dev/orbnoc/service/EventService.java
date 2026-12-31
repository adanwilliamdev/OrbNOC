package dev.orbnoc.service;

import dev.orbnoc.domain.Event;
import dev.orbnoc.repo.EventRepository;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EventService {

    private final EventRepository events;

    public EventService(EventRepository events) {
        this.events = events;
    }

    /** Deve rodar dentro de uma transação do chamador: o evento e a fila de notificações são gravados juntos. */
    public Event record(Long userId, Long deviceId, String kind, String severity, String message) {
        Event e = new Event();
        e.setUserId(userId);
        e.setDeviceId(deviceId);
        e.setKind(kind);
        e.setSeverity(severity);
        e.setMessage(message);
        e.setNotifyPending(true); // entra na fila de notificações na mesma transação (ver NotificationDispatcher)
        return events.save(e);
    }

    /** Como {@link #record}, mas notificando um só canal. */
    public Event recordFor(String channel, Long userId, Long deviceId, String severity, String message) {
        Event e = new Event();
        e.setUserId(userId);
        e.setDeviceId(deviceId);
        e.setKind("offline");
        e.setSeverity(severity);
        e.setMessage(message);
        e.setNotifyPending(true);
        e.setNotifyChannel(channel);
        return events.save(e);
    }

    public List<Event> list(Long userId, boolean unreadOnly, int limit) {
        return unreadOnly
                ? events.findByUserIdAndAcknowledgedAtIsNullOrderByCreatedAtDescIdDesc(userId, limit)
                : events.findByUserIdOrderByCreatedAtDescIdDesc(userId, limit);
    }

    public List<Event> forDevice(Long userId, Long deviceId, int limit) {
        return events.findByDevice(userId, deviceId, limit);
    }

    public long unreadCount(Long userId) {
        return events.countByUserIdAndAcknowledgedAtIsNull(userId);
    }

    @Transactional
    public boolean acknowledge(Long userId, Long eventId) {
        return events.findByIdAndUserId(eventId, userId).map(e -> {
            if (e.getAcknowledgedAt() == null) e.setAcknowledgedAt(Instant.now());
            events.save(e);
            return true;
        }).orElse(false);
    }

    @Transactional
    public int acknowledgeAll(Long userId) {
        return events.acknowledgeAll(userId, Instant.now());
    }
}
