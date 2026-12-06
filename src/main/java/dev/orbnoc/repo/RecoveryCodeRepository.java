package dev.orbnoc.repo;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Códigos de recuperação do 2FA (só o hash fica no banco; cada código vale uma única vez). */
@Repository
public class RecoveryCodeRepository {

    private final JdbcTemplate jdbc;

    public RecoveryCodeRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Troca todos os códigos do usuário pelos novos (os antigos, usados ou não, deixam de valer). */
    public void replaceAll(Long userId, List<String> hashes) {
        deleteAll(userId);
        jdbc.batchUpdate(
                "INSERT INTO user_recovery_codes (user_id, code_hash) VALUES (?, ?)",
                hashes,
                hashes.size(),
                (ps, hash) -> {
                    ps.setLong(1, userId);
                    ps.setString(2, hash);
                });
    }

    /** Consome o código se existir e ainda não tiver sido usado. Atômico: dois usos simultâneos, só um passa. */
    public boolean consume(Long userId, String hash) {
        return jdbc.update(
                        "UPDATE user_recovery_codes SET used_at = now() "
                                + "WHERE user_id = ? AND code_hash = ? AND used_at IS NULL",
                        userId, hash)
                == 1;
    }

    public int countUnused(Long userId) {
        Integer n = jdbc.queryForObject(
                "SELECT count(*) FROM user_recovery_codes WHERE user_id = ? AND used_at IS NULL", Integer.class, userId);
        return n == null ? 0 : n;
    }

    public void deleteAll(Long userId) {
        jdbc.update("DELETE FROM user_recovery_codes WHERE user_id = ?", userId);
    }
}
