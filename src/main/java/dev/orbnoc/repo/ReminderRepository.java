package dev.orbnoc.repo;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ReminderRepository {

    public record Setting(int afterMinutes, String channel) {}

    public record Due(long incidentId, long userId, long deviceId, int afterMinutes, String channel) {}

    private final JdbcTemplate jdbc;

    public ReminderRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Setting> find(long userId) {
        return jdbc.query(
                        "SELECT after_minutes, channel FROM reminder_settings WHERE user_id = ?",
                        (rs, n) -> new Setting(rs.getInt(1), rs.getString(2)), userId)
                .stream()
                .findFirst();
    }

    public void save(long userId, Setting s) {
        jdbc.update(
                "INSERT INTO reminder_settings (user_id, after_minutes, channel) VALUES (?, ?, ?) "
                        + "ON CONFLICT (user_id) DO UPDATE SET after_minutes = EXCLUDED.after_minutes, "
                        + "channel = EXCLUDED.channel",
                userId, s.afterMinutes(), s.channel());
    }

    public void delete(long userId) {
        jdbc.update("DELETE FROM reminder_settings WHERE user_id = ?", userId);
    }

    public List<Due> due(Instant now) {
        return jdbc.query(
                "SELECT i.id, i.user_id, i.device_id, r.after_minutes, r.channel FROM incidents i "
                        + "JOIN reminder_settings r ON r.user_id = i.user_id JOIN devices d ON d.id = i.device_id "
                        + "WHERE i.resolved_at IS NULL AND i.reminded_at IS NULL AND d.status = 'offline' "
                        + "AND i.started_at <= ?::timestamptz - make_interval(mins => r.after_minutes)",
                (rs, n) -> new Due(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getInt(4), rs.getString(5)),
                Rows.ts(now));
    }

    public void markReminded(long incidentId) {
        jdbc.update("UPDATE incidents SET reminded_at = now() WHERE id = ?", incidentId);
    }
}
