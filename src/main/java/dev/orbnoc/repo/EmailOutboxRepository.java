package dev.orbnoc.repo;

import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Fila dos alertas que aguardam o próximo e-mail agrupado. */
@Repository
public class EmailOutboxRepository {

    public record Pending(long eventId, String kind, String message, String device, String host, Instant at) {}

    private final JdbcTemplate jdbc;

    public EmailOutboxRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void add(Long userId, Long eventId) {
        jdbc.update("INSERT INTO email_outbox (event_id, user_id) VALUES (?, ?) ON CONFLICT (event_id) DO NOTHING",
                eventId, userId);
    }

    /** Usuários cujo aviso mais antigo já esperou o suficiente. */
    public List<Long> usersWaitingSince(Instant cutoff) {
        return jdbc.queryForList(
                "SELECT user_id FROM email_outbox GROUP BY user_id HAVING min(created_at) <= ?",
                Long.class, Rows.ts(cutoff));
    }

    /** Reserva o envio deste intervalo; só uma réplica consegue. */
    public boolean claimSlot(Long userId, Instant now, Instant notAfter) {
        return jdbc.update(
                        "UPDATE notification_channels SET last_sent_at = ? WHERE user_id = ? AND kind = 'email' "
                                + "AND enabled AND (last_sent_at IS NULL OR last_sent_at <= ?)",
                        Rows.ts(now), userId, Rows.ts(notAfter))
                == 1;
    }

    public List<Pending> pending(Long userId, int limit) {
        return jdbc.query(
                "SELECT e.id, e.kind, e.message, d.name, d.ip, e.created_at FROM email_outbox o "
                        + "JOIN events e ON e.id = o.event_id LEFT JOIN devices d ON d.id = e.device_id "
                        + "WHERE o.user_id = ? ORDER BY e.created_at, e.id LIMIT ?",
                (rs, i) -> new Pending(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getString(5), Rows.instant(rs, "created_at")),
                userId, limit);
    }

    public void remove(List<Long> eventIds) {
        jdbc.batchUpdate("DELETE FROM email_outbox WHERE event_id = ?", eventIds.stream().map(id -> new Object[] {id}).toList());
    }

    public void removeAll(Long userId) {
        jdbc.update("DELETE FROM email_outbox WHERE user_id = ?", userId);
    }

    public void removeOlderThan(Instant cutoff) {
        jdbc.update("DELETE FROM email_outbox WHERE created_at < ?", Rows.ts(cutoff));
    }
}
