-- Queda silenciada continua em observação: se persistir depois do silêncio, gera novo alerta.
ALTER TABLE events ADD COLUMN notify_deferred BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE events ADD COLUMN deferred_clear_since TIMESTAMPTZ;
CREATE INDEX ix_events_adiados ON events (device_id) WHERE notify_deferred;

-- Amostras colhidas em manutenção ficam fora do SLA.
ALTER TABLE metrics ADD COLUMN maintenance BOOLEAN NOT NULL DEFAULT FALSE;
