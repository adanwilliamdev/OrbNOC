-- A comunidade SNMP passa a ser cifrada pela aplicação; o texto cifrado não cabe em VARCHAR(255).
ALTER TABLE devices ALTER COLUMN keyword TYPE TEXT;
