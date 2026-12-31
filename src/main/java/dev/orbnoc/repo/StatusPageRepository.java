package dev.orbnoc.repo;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class StatusPageRepository {

    public record Page(long id, long userId, String groupName, String slug) {}

    public record Outage(String device, Instant startedAt, Instant resolvedAt) {}

    private final JdbcTemplate jdbc;

    public StatusPageRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private List<Page> query(String where, Object arg) {
        return jdbc.query(
                "SELECT p.id, p.user_id, p.group_name, p.slug FROM status_pages p "
                        + "JOIN users u ON u.id = p.user_id WHERE u.is_active AND " + where + " ORDER BY p.group_name",
                (rs, n) -> new Page(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4)), arg);
    }

    public List<Page> findByUser(long userId) {
        return query("p.user_id = ?", userId);
    }

    public Optional<Page> findBySlug(String slug) {
        return query("p.slug = ?", slug).stream().findFirst();
    }

    public void create(long userId, String group, String slug) {
        jdbc.update(
                "INSERT INTO status_pages (user_id, group_name, slug) VALUES (?, ?, ?) "
                        + "ON CONFLICT (user_id, group_name) DO NOTHING",
                userId, group, slug);
    }

    public void delete(long userId, long id) {
        jdbc.update("DELETE FROM status_pages WHERE id = ? AND user_id = ?", id, userId);
    }

    public List<Outage> outages(long userId, String group, Instant since) {
        return jdbc.query(
                "SELECT d.name, i.started_at, i.resolved_at FROM incidents i JOIN devices d ON d.id = i.device_id "
                        + "WHERE i.user_id = ? AND d.group_name = ? AND (i.resolved_at IS NULL OR i.started_at >= ?) "
                        + "ORDER BY i.started_at DESC LIMIT 20",
                (rs, n) -> new Outage(
                        rs.getString("name"), Rows.instant(rs, "started_at"), Rows.instant(rs, "resolved_at")),
                userId, group, Rows.ts(since));
    }
}
