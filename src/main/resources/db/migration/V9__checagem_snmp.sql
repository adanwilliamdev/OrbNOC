ALTER TABLE devices DROP CONSTRAINT ck_devices_check_type;
ALTER TABLE devices ADD CONSTRAINT ck_devices_check_type
    CHECK (check_type IN ('icmp', 'tcp', 'http', 'https', 'ssl', 'dns', 'snmp'));
