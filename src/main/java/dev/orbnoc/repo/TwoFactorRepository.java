package dev.orbnoc.repo;

import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Segredo TOTP e códigos de recuperação. Ficam fora de {@code UserRepository} para não circular pela aplicação. */
@Repository
public class TwoFactorRepository {

    public record State(String secretEncrypted, boolean enabled, Long lastStep) {}

    private final JdbcTemplate jdbc;

    public TwoFactorRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<State> find(Long userId) {
        return jdbc.query(
                        "SELECT totp_secret_encrypted, totp_enabled, totp_last_step FROM users WHERE id = ?",
                        (rs, i) -> new State(rs.getString(1), rs.getBoolean(2), Rows.longOrNull(rs, "totp_last_step")),
                        userId)
                .stream()
                .findFirst();
    }

    /** Guarda o segredo ainda não confirmado; não mexe em quem já está ativo. */
    public boolean savePending(Long userId, String secretEncrypted) {
        return jdbc.update(
                        "UPDATE users SET totp_secret_encrypted = ?, totp_last_step = NULL "
                                + "WHERE id = ? AND NOT totp_enabled",
                        secretEncrypted, userId)
                == 1;
    }

    public void reencrypt(Long userId, String secretEncrypted) {
        jdbc.update("UPDATE users SET totp_secret_encrypted = ? WHERE id = ?", secretEncrypted, userId);
    }

    public void enable(Long userId) {
        jdbc.update("UPDATE users SET totp_enabled = TRUE WHERE id = ?", userId);
    }

    /** Marca o passo como usado; {@code false} se outro pedido já o usou (ou um mais novo). */
    public boolean consumeStep(Long userId, long step) {
        return jdbc.update(
                        "UPDATE users SET totp_last_step = ? WHERE id = ? AND (totp_last_step IS NULL OR totp_last_step < ?)",
                        step, userId, step)
                == 1;
    }

    public boolean consumeRecoveryCode(Long userId, String hash) {
        return jdbc.update(
                        "UPDATE user_recovery_codes SET used_at = now() "
                                + "WHERE user_id = ? AND code_hash = ? AND used_at IS NULL",
                        userId, hash)
                == 1;
    }

    public void replaceRecoveryCodes(Long userId, List<String> hashes) {
        jdbc.update("DELETE FROM user_recovery_codes WHERE user_id = ?", userId);
        for (String hash : hashes) {
            jdbc.update("INSERT INTO user_recovery_codes (user_id, code_hash) VALUES (?, ?)", userId, hash);
        }
    }

    public int remainingCodes(Long userId) {
        Integer n = jdbc.queryForObject(
                "SELECT count(*) FROM user_recovery_codes WHERE user_id = ? AND used_at IS NULL", Integer.class, userId);
        return n == null ? 0 : n;
    }

    public void clear(Long userId) {
        jdbc.update(
                "UPDATE users SET totp_secret_encrypted = NULL, totp_enabled = FALSE, totp_last_step = NULL WHERE id = ?",
                userId);
        jdbc.update("DELETE FROM user_recovery_codes WHERE user_id = ?", userId);
    }
}
