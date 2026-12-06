-- 2FA: anti-replay do TOTP (último passo de 30 s já aceito) e códigos de recuperação de uso único.
ALTER TABLE users ADD COLUMN totp_last_step BIGINT;

CREATE TABLE user_recovery_codes (
    id         BIGSERIAL    PRIMARY KEY,
    user_id    BIGINT       NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    -- SHA-256 (hex) do código; o código em claro só é mostrado uma vez, na geração
    code_hash  VARCHAR(64)  NOT NULL,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    used_at    TIMESTAMPTZ,
    UNIQUE (user_id, code_hash)
);

-- Rate limit compartilhado entre réplicas. UNLOGGED: sem WAL, é mais barata e pode se perder
-- num crash do banco (o efeito é só zerar as janelas de limite).
CREATE UNLOGGED TABLE rate_limits (
    key        VARCHAR(255) PRIMARY KEY,
    hits       INTEGER      NOT NULL,
    expires_at TIMESTAMPTZ  NOT NULL
);
CREATE INDEX ix_rate_limits_expires_at ON rate_limits (expires_at);
