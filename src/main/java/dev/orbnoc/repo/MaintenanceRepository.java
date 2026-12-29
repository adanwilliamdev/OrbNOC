package dev.orbnoc.repo;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalTime;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class MaintenanceRepository {

    public record Row(
            long id, Long deviceId, String groupName, String days, LocalTime start, int durationMinutes, String timezone) {}

    private final JdbcTemplate jdbc;

    public MaintenanceRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static Row map(ResultSet rs, int i) throws SQLException {
        return new Row(
                rs.getLong("id"), Rows.longOrNull(rs, "device_id"), rs.getString("group_name"), rs.getString("days"),
                rs.getObject("start_time", LocalTime.class), rs.getInt("duration_minutes"), rs.getString("timezone"));
    }

    public List<Row> findByUser(Long userId) {
        return jdbc.query(
                "SELECT id, device_id, group_name, days, start_time, duration_minutes, timezone "
                        + "FROM maintenance_windows WHERE user_id = ? ORDER BY id",
                MaintenanceRepository::map, userId);
    }

    public int count(Long userId) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM maintenance_windows WHERE user_id = ?", Integer.class, userId);
        return n == null ? 0 : n;
    }

    public long insert(Long userId, Row r) {
        Long id = jdbc.queryForObject(
                "INSERT INTO maintenance_windows (user_id, device_id, group_name, days, start_time, duration_minutes, "
                        + "timezone) VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id",
                Long.class, userId, r.deviceId(), r.groupName(), r.days(), r.start(), r.durationMinutes(), r.timezone());
        return id == null ? 0 : id;
    }

    public boolean delete(Long userId, long id) {
        return jdbc.update("DELETE FROM maintenance_windows WHERE id = ? AND user_id = ?", id, userId) == 1;
    }
}
