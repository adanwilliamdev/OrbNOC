-- Sessões individuais: cada login (cookie) tem a sua linha, então sair em um dispositivo não derruba os outros.
-- token_version continua valendo como revogação geral (troca de senha, 2FA, desativação do usuário).
CREATE TABLE user_sessions (
    id         VARCHAR(32)  PRIMARY KEY,
    user_id    BIGINT       NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    expires_at TIMESTAMPTZ  NOT NULL,
    ip_address VARCHAR(64)
);
CREATE INDEX ix_user_sessions_user_id ON user_sessions (user_id);
-- A limpeza das sessões vencidas filtra só por data.
CREATE INDEX ix_user_sessions_expires_at ON user_sessions (expires_at);
