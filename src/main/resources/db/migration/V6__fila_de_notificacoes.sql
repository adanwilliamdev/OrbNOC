-- Fila de notificações (outbox): o evento e a intenção de notificar são gravados na mesma transação,
-- então uma queda do processo entre o commit e o envio não perde mais o alerta.
--
--   notify_pending     o evento ainda precisa ser entregue aos canais do usuário
--   notify_lease_until reserva temporária feita por quem está entregando (expira sozinha se ele cair)
--   notified_at        quando a entrega terminou (com sucesso, falha definitiva ou silenciada)
--
-- Eventos antigos nascem com notify_pending = FALSE: nada é reenviado ao aplicar esta migração.

ALTER TABLE events
    ADD COLUMN notify_pending     BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN notify_lease_until TIMESTAMPTZ,
    ADD COLUMN notified_at        TIMESTAMPTZ;

CREATE INDEX ix_events_notify_pending ON events (id) WHERE notify_pending;
