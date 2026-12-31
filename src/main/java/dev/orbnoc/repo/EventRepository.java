package dev.orbnoc.repo;

import dev.orbnoc.domain.Event;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class EventRepository {

    private static final String COLUMNS =
            "id, user_id, device_id, kind, severity, message, created_at, acknowledged_at, notify_channel";

    private static final RowMapper<Event> MAPPER = EventRepository::map;

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;

    public EventRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.named = new NamedParameterJdbcTemplate(jdbc);
    }

    private static Event map(ResultSet rs, int row) throws SQLException {
        Event e = new Event();
        e.setId(rs.getLong("id"));
        e.setUserId(rs.getLong("user_id"));
        e.setDeviceId(Rows.longOrNull(rs, "device_id"));
        e.setKind(rs.getString("kind"));
        e.setSeverity(rs.getString("severity"));
        e.setMessage(rs.getString("message"));
        e.setCreatedAt(Rows.instant(rs, "created_at"));
        e.setAcknowledgedAt(Rows.instant(rs, "acknowledged_at"));
        e.setNotifyChannel(rs.getString("notify_channel"));
        return e;
    }

    public List<Event> findByUserIdOrderByCreatedAtDescIdDesc(Long userId, int limit) {
        return jdbc.query(
                "SELECT " + COLUMNS + " FROM events WHERE user_id = ? ORDER BY created_at DESC, id DESC LIMIT ?",
                MAPPER, userId, limit);
    }

    public List<Event> findByUserIdAndAcknowledgedAtIsNullOrderByCreatedAtDescIdDesc(Long userId, int limit) {
        return jdbc.query(
                "SELECT " + COLUMNS + " FROM events WHERE user_id = ? AND acknowledged_at IS NULL "
                        + "ORDER BY created_at DESC, id DESC LIMIT ?",
                MAPPER, userId, limit);
    }

    public List<Event> findByDevice(Long userId, Long deviceId, int limit) {
        return jdbc.query(
                "SELECT " + COLUMNS + " FROM events WHERE user_id = ? AND device_id = ? "
                        + "ORDER BY created_at DESC, id DESC LIMIT ?",
                MAPPER, userId, deviceId, limit);
    }

    public List<Event> findByIdInOrderByIdAsc(Collection<Long> ids) {
        if (ids.isEmpty()) return List.of();
        return named.query(
                "SELECT " + COLUMNS + " FROM events WHERE id IN (:ids) ORDER BY id",
                new MapSqlParameterSource("ids", ids), MAPPER);
    }

    public Optional<Event> findByIdAndUserId(Long id, Long userId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM events WHERE id = ? AND user_id = ?", MAPPER, id, userId)
                .stream()
                .findFirst();
    }

    public long countByUserIdAndAcknowledgedAtIsNull(Long userId) {
        Long n = jdbc.queryForObject(
                "SELECT count(*) FROM events WHERE user_id = ? AND acknowledged_at IS NULL", Long.class, userId);
        return n == null ? 0 : n;
    }

    public long count() {
        Long n = jdbc.queryForObject("SELECT count(*) FROM events", Long.class);
        return n == null ? 0 : n;
    }

    public Event save(Event e) {
        if (e.getId() == null) {
            Long id = jdbc.queryForObject(
                    "INSERT INTO events (user_id, device_id, kind, severity, message, created_at, acknowledged_at, "
                            + "notify_pending, notify_channel) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id",
                    Long.class, e.getUserId(), e.getDeviceId(), e.getKind(), e.getSeverity(), e.getMessage(),
                    Rows.ts(e.getCreatedAt()), Rows.ts(e.getAcknowledgedAt()), e.isNotifyPending(),
                    e.getNotifyChannel());
            e.setId(id);
        } else {
            jdbc.update(
                    "UPDATE events SET device_id = ?, kind = ?, severity = ?, message = ?, acknowledged_at = ? "
                            + "WHERE id = ?",
                    e.getDeviceId(), e.getKind(), e.getSeverity(), e.getMessage(), Rows.ts(e.getAcknowledgedAt()),
                    e.getId());
        }
        return e;
    }

    /**
     * Reserva até {@code limit} eventos com notificação pendente, na ordem de criação, e devolve os ids.
     * A reserva dura {@code leaseSeconds}: se quem reservou cair antes de {@link #markNotified}, o
     * evento volta a ficar disponível quando ela vence (entrega "pelo menos uma vez"). É uma única
     * instrução curta, com {@code SKIP LOCKED}, então várias réplicas não pegam o mesmo evento e
     * nenhuma conexão fica presa durante o envio. Usa o relógio do banco.
     */
    public List<Long> claimPendingNotifications(int limit, int leaseSeconds) {
        List<Long> ids = jdbc.queryForList(
                "UPDATE events SET notify_lease_until = now() + (? * interval '1 second') WHERE id IN ("
                        + "SELECT id FROM events WHERE notify_pending "
                        + "AND (notify_lease_until IS NULL OR notify_lease_until < now()) "
                        + "ORDER BY id LIMIT ? FOR UPDATE SKIP LOCKED) RETURNING id",
                Long.class, leaseSeconds, limit);
        return ids.stream().sorted().toList();
    }

    /** Encerra a entrega do evento (enviado, falha definitiva ou silenciado). */
    public void markNotified(Long id) {
        jdbc.update(
                "UPDATE events SET notify_pending = FALSE, notify_lease_until = NULL, notified_at = now() "
                        + "WHERE id = ?",
                id);
    }

    /** Queda silenciada, ainda à espera de decisão. */
    public record Deferred(long userId, long deviceId, Instant clearSince) {}

    public void defer(Long id) {
        jdbc.update("UPDATE events SET notify_deferred = TRUE, deferred_clear_since = NULL WHERE id = ?", id);
    }

    /** Uma linha por dispositivo. */
    public List<Deferred> findDeferred() {
        return jdbc.query(
                "SELECT DISTINCT ON (device_id) user_id, device_id, deferred_clear_since FROM events "
                        + "WHERE notify_deferred AND device_id IS NOT NULL ORDER BY device_id, id DESC",
                (rs, n) -> new Deferred(
                        rs.getLong("user_id"), rs.getLong("device_id"), Rows.instant(rs, "deferred_clear_since")));
    }

    public void setDeferredClearSince(long deviceId, Instant since) {
        jdbc.update(
                "UPDATE events SET deferred_clear_since = ? WHERE device_id = ? AND notify_deferred",
                Rows.ts(since), deviceId);
    }

    public void clearDeferred(long deviceId) {
        jdbc.update(
                "UPDATE events SET notify_deferred = FALSE, deferred_clear_since = NULL "
                        + "WHERE device_id = ? AND notify_deferred",
                deviceId);
    }

    public long countPendingNotifications() {
        Long n = jdbc.queryForObject("SELECT count(*) FROM events WHERE notify_pending", Long.class);
        return n == null ? 0 : n;
    }

    public int acknowledgeAll(Long userId, Instant now) {
        return jdbc.update(
                "UPDATE events SET acknowledged_at = ? WHERE user_id = ? AND acknowledged_at IS NULL",
                Rows.ts(now), userId);
    }

    public int deleteOlderThan(Instant cutoff) {
        return Rows.deleteInBatches(
                jdbc,
                "DELETE FROM events WHERE id IN (SELECT id FROM events WHERE created_at < ? ORDER BY id LIMIT ?)",
                Rows.ts(cutoff));
    }
}
