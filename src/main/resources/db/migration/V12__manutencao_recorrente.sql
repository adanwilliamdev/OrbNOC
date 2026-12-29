-- Janelas de manutenção semanais: silenciam os alertas; a checagem continua.
CREATE TABLE maintenance_windows (
    id               BIGSERIAL    PRIMARY KEY,
    user_id          BIGINT       NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    device_id        BIGINT       REFERENCES devices (id) ON DELETE CASCADE,
    group_name       VARCHAR(100),
    -- dias em que a janela COMEÇA: ISO, 1 = segunda ... 7 = domingo (ex.: '1,3,5')
    days             VARCHAR(20)  NOT NULL,
    start_time       TIME         NOT NULL,
    duration_minutes INTEGER      NOT NULL,
    timezone         VARCHAR(64)  NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_maintenance_target CHECK ((device_id IS NULL) <> (group_name IS NULL)),
    CONSTRAINT ck_maintenance_duration CHECK (duration_minutes BETWEEN 1 AND 1440)
);
CREATE INDEX ix_maintenance_user ON maintenance_windows (user_id);
