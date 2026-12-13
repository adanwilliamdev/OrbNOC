-- Novos tipos de checagem (http, https, ssl, dns), grupos e alerta de certificado.

ALTER TABLE devices
    ADD COLUMN http_path        VARCHAR(512),
    ADD COLUMN expected_status  VARCHAR(50),
    ADD COLUMN keyword          VARCHAR(255),
    ADD COLUMN dns_record_type  VARCHAR(10),
    ADD COLUMN dns_expected     VARCHAR(255),
    ADD COLUMN cert_warn_days   INTEGER,
    ADD COLUMN cert_days_left   INTEGER,
    ADD COLUMN cert_alerted     BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN last_http_status INTEGER,
    ADD COLUMN group_name       VARCHAR(100);

ALTER TABLE devices DROP CONSTRAINT ck_devices_check_type;
ALTER TABLE devices ADD CONSTRAINT ck_devices_check_type
    CHECK (check_type IN ('icmp', 'tcp', 'http', 'https', 'ssl', 'dns'));

-- Antes o host era único por usuário. Agora o que identifica um monitor é o conjunto
-- host + tipo + porta + caminho + registro, então dá para vigiar ping, HTTPS e certificado do mesmo host.
ALTER TABLE devices DROP CONSTRAINT uq_devices_user_ip;
CREATE UNIQUE INDEX uq_devices_user_target ON devices (
    user_id, ip, check_type, COALESCE(port, 0), COALESCE(http_path, ''), COALESCE(dns_record_type, ''));

CREATE INDEX ix_devices_user_group ON devices (user_id, group_name);
