-- Remove a verificação em duas etapas: segredos TOTP, códigos de recuperação e colunas auxiliares.
-- A auditoria antiga (access_logs) é preservada.
DROP TABLE user_recovery_codes;

ALTER TABLE users
    DROP COLUMN totp_secret_encrypted,
    DROP COLUMN totp_enabled,
    DROP COLUMN totp_last_step;
