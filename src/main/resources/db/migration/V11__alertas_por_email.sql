-- Canal de e-mail: o destino é um endereço (até 255) e os avisos são agrupados antes do envio.
ALTER TABLE notification_channels ALTER COLUMN target TYPE VARCHAR(255);
-- Último e-mail de alerta enviado (ou tentado): limita a frequência por usuário, entre réplicas.
ALTER TABLE notification_channels ADD COLUMN last_sent_at TIMESTAMPTZ;

-- Eventos à espera do próximo e-mail. Ficam no banco para sobreviver a um restart.
CREATE TABLE email_outbox (
    event_id   BIGINT      PRIMARY KEY REFERENCES events (id) ON DELETE CASCADE,
    user_id    BIGINT      NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX ix_email_outbox_user ON email_outbox (user_id, created_at);
