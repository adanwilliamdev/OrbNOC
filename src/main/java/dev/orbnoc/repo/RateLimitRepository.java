package dev.orbnoc.repo;

import dev.orbnoc.core.RateLimitStore;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Janelas de rate limit na tabela {@code rate_limits}: compartilhadas entre réplicas e preservadas
 * num restart do app. O relógio é o do banco ({@code now()}), então réplicas com horário
 * ligeiramente diferente concordam sobre quando a janela vence. Cada {@code hit} é um único
 * upsert atômico.
 */
@Repository
public class RateLimitRepository implements RateLimitStore {

    /** A coluna tem 255; chaves maiores (usuário longo no login) viram um hash de tamanho fixo. */
    private static final int MAX_KEY = 200;

    private final JdbcTemplate jdbc;

    public RateLimitRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public int hit(String key, int windowSeconds) {
        Integer hits = jdbc.queryForObject(
                "INSERT INTO rate_limits (key, hits, expires_at) VALUES (?, 1, now() + ? * interval '1 second') "
                        + "ON CONFLICT (key) DO UPDATE SET "
                        + "hits = CASE WHEN rate_limits.expires_at <= now() THEN 1 ELSE rate_limits.hits + 1 END, "
                        + "expires_at = CASE WHEN rate_limits.expires_at <= now() "
                        + "THEN EXCLUDED.expires_at ELSE rate_limits.expires_at END "
                        + "RETURNING hits",
                Integer.class, normalize(key), windowSeconds);
        return hits == null ? 1 : hits;
    }

    @Override
    public int count(String key) {
        return jdbc.query("SELECT hits FROM rate_limits WHERE key = ? AND expires_at > now()",
                        (rs, row) -> rs.getInt(1), normalize(key))
                .stream()
                .findFirst()
                .orElse(0);
    }

    @Override
    public void clear(String key) {
        jdbc.update("DELETE FROM rate_limits WHERE key = ?", normalize(key));
    }

    @Override
    public void clearAll() {
        jdbc.update("DELETE FROM rate_limits");
    }

    @Override
    public void purgeExpired() {
        Rows.deleteInBatches(
                jdbc,
                "DELETE FROM rate_limits WHERE key IN (SELECT key FROM rate_limits WHERE expires_at < ? LIMIT ?)",
                Rows.ts(Instant.now()));
    }

    static String normalize(String key) {
        if (key.length() <= MAX_KEY) return key;
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            return key.substring(0, 32) + "#" + HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
