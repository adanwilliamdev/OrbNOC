-- Incidente = uma queda do começo ao fim. Mantido por trigger sobre events, na mesma transação.
CREATE TABLE incidents (
    id          BIGSERIAL PRIMARY KEY,
    user_id     BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    device_id   BIGINT NOT NULL REFERENCES devices(id) ON DELETE CASCADE,
    started_at  TIMESTAMPTZ NOT NULL,
    resolved_at TIMESTAMPTZ
);
CREATE UNIQUE INDEX ux_incidents_aberto ON incidents (device_id) WHERE resolved_at IS NULL;
CREATE INDEX ix_incidents_usuario ON incidents (user_id, started_at DESC);

CREATE FUNCTION registrar_incidente() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.device_id IS NULL THEN
        RETURN NEW;
    END IF;
    IF NEW.kind = 'offline' THEN
        INSERT INTO incidents (user_id, device_id, started_at)
        VALUES (NEW.user_id, NEW.device_id, NEW.created_at)
        ON CONFLICT (device_id) WHERE resolved_at IS NULL DO NOTHING;
    ELSIF NEW.kind = 'recovered' THEN
        UPDATE incidents SET resolved_at = NEW.created_at
        WHERE device_id = NEW.device_id AND resolved_at IS NULL;
    END IF;
    RETURN NEW;
END $$;

CREATE TRIGGER trg_events_incidente AFTER INSERT ON events
    FOR EACH ROW EXECUTE FUNCTION registrar_incidente();

-- Reconstrói o histórico a partir dos eventos que ainda existem.
INSERT INTO incidents (user_id, device_id, started_at, resolved_at)
SELECT e.user_id, e.device_id, e.created_at, r.created_at
FROM (SELECT *, lag(kind) OVER (PARTITION BY device_id ORDER BY created_at, id) AS anterior
      FROM events WHERE device_id IS NOT NULL AND kind IN ('offline', 'recovered')) e
LEFT JOIN LATERAL (SELECT created_at FROM events x
      WHERE x.device_id = e.device_id AND x.kind = 'recovered' AND x.created_at >= e.created_at
      ORDER BY x.created_at LIMIT 1) r ON TRUE
WHERE e.kind = 'offline' AND e.anterior IS DISTINCT FROM 'offline';
