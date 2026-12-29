package dev.orbnoc.service;

import dev.orbnoc.core.SnmpCommunity;
import dev.orbnoc.repo.DeviceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * No arranque, cifra comunidades SNMP ainda em texto puro e recifra as que usam a chave anterior.
 * É idempotente e seguro com várias réplicas (só grava se o valor não mudou desde a leitura).
 */
@Component
public class SnmpCommunityMigration implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SnmpCommunityMigration.class);

    private final DeviceRepository devices;
    private final SnmpCommunity communities;

    public SnmpCommunityMigration(DeviceRepository devices, SnmpCommunity communities) {
        this.devices = devices;
        this.communities = communities;
    }

    @Override
    public void run(ApplicationArguments args) {
        int changed = 0;
        for (var entry : devices.findSnmpCommunities().entrySet()) {
            String sealed = communities.reseal(entry.getValue());
            if (sealed != null) changed += devices.replaceCommunity(entry.getKey(), entry.getValue(), sealed);
        }
        if (changed > 0) log.info("Comunidades SNMP cifradas/recifradas: {}", changed);
    }
}
