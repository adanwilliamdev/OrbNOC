package dev.orbnoc.repo;

import java.time.Instant;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Sessões individuais (uma por login): permitem encerrar só a sessão atual. */
@Repository
public class SessionRepository {

    private final JdbcTemplate jdbc;

    public SessionRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void create(String id, Long userId, Instant expiresAt, String ip) {
        jdbc.update(
                "INSERT INTO user_sessions (id, user_id, expires_at, ip_address) VALUES (?, ?, ?, ?)",
                id, userId, Rows.ts(expiresAt), ip == null ? null : (ip.length() > 64 ? ip.substring(0, 64) : ip));
    }

    /** A sessão existe, é do usuário e ainda não venceu? */
    public boolean isActive(String id, Long userId, Instant now) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM user_sessions WHERE id = ? AND user_id = ? AND expires_at > ?)",
                Boolean.class, id, userId, Rows.ts(now)));
    }

    public void delete(String id) {
        jdbc.update("DELETE FROM user_sessions WHERE id = ?", id);
    }

    public int deleteExpired(Instant now) {
        return Rows.deleteInBatches(
                jdbc,
                "DELETE FROM user_sessions WHERE id IN (SELECT id FROM user_sessions WHERE expires_at < ? LIMIT ?)",
                Rows.ts(now));
    }
}
