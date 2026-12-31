ALTER TABLE devices ADD COLUMN paused BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE events ADD COLUMN notify_channel VARCHAR(20);
ALTER TABLE incidents ADD COLUMN reminded_at TIMESTAMPTZ;
CREATE TABLE reminder_settings (
    user_id       BIGINT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    after_minutes INTEGER NOT NULL,
    channel       VARCHAR(20) NOT NULL
);

CREATE TABLE status_pages (
    id         BIGSERIAL PRIMARY KEY,
    user_id    BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    group_name VARCHAR(100) NOT NULL,
    slug       VARCHAR(32) NOT NULL UNIQUE,
    UNIQUE (user_id, group_name)
);
