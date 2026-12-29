-- Verificação em duas etapas (TOTP), opcional por usuário. A V7 apagou a versão anterior:
-- quem usava precisa cadastrar de novo.
ALTER TABLE users
    ADD COLUMN totp_secret_encrypted TEXT,
    ADD COLUMN totp_enabled          BOOLEAN NOT NULL DEFAULT FALSE,
    -- último passo de 30 s aceito: o mesmo código não vale duas vezes
    ADD COLUMN totp_last_step        BIGINT;

CREATE TABLE user_recovery_codes (
    id        BIGSERIAL   PRIMARY KEY,
    user_id   BIGINT      NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    code_hash VARCHAR(64) NOT NULL,
    used_at   TIMESTAMPTZ,
    UNIQUE (user_id, code_hash)
);
