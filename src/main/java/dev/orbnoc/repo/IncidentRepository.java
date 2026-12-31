package dev.orbnoc.repo;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Leitura dos incidentes; a escrita é feita pelo trigger da migração V8. */
@Repository
public class IncidentRepository {

    public record Incident(String device, Instant startedAt, Instant resolvedAt) {
        public boolean open() {
            return resolvedAt == null;
        }

        public String duration() {
            Duration d = Duration.between(startedAt, open() ? Instant.now() : resolvedAt);
            return format(d.getSeconds());
        }
    }

    public record Summary(long total, long open, Long mttrSeconds) {
        public String mttr() {
            return mttrSeconds == null ? "—" : format(mttrSeconds);
        }
    }

    private final JdbcTemplate jdbc;

    public IncidentRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Incident> recent(Long userId, Instant since) {
        return jdbc.query(
                "SELECT d.name, i.started_at, i.resolved_at FROM incidents i JOIN devices d ON d.id = i.device_id "
                        + "WHERE i.user_id = ? AND (i.resolved_at IS NULL OR i.started_at >= ?) "
                        + "ORDER BY (i.resolved_at IS NULL) DESC, i.started_at DESC LIMIT 200",
                (rs, n) -> new Incident(
                        rs.getString("name"), Rows.instant(rs, "started_at"), Rows.instant(rs, "resolved_at")),
                userId, Rows.ts(since));
    }

    public List<Incident> forDevice(Long userId, Long deviceId, int limit) {
        return jdbc.query(
                "SELECT d.name, i.started_at, i.resolved_at FROM incidents i JOIN devices d ON d.id = i.device_id "
                        + "WHERE i.user_id = ? AND i.device_id = ? ORDER BY i.started_at DESC LIMIT ?",
                (rs, n) -> new Incident(
                        rs.getString("name"), Rows.instant(rs, "started_at"), Rows.instant(rs, "resolved_at")),
                userId, deviceId, limit);
    }

    public Summary summary(Long userId, Instant since) {
        return jdbc.queryForObject(
                "SELECT count(*) AS total, count(*) FILTER (WHERE resolved_at IS NULL) AS abertos, "
                        + "avg(extract(epoch FROM resolved_at - started_at))::bigint AS mttr FROM incidents "
                        + "WHERE user_id = ? AND (resolved_at IS NULL OR started_at >= ?)",
                (rs, n) -> new Summary(rs.getLong("total"), rs.getLong("abertos"), Rows.longOrNull(rs, "mttr")),
                userId, Rows.ts(since));
    }

    static String format(long seconds) {
        if (seconds < 60) return seconds + " s";
        if (seconds < 3600) return seconds / 60 + " min";
        if (seconds < 86400) return seconds / 3600 + " h " + seconds % 3600 / 60 + " min";
        return seconds / 86400 + " d " + seconds % 86400 / 3600 + " h";
    }
}
