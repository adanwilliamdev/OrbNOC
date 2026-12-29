package dev.orbnoc.web.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.orbnoc.core.SnmpCommunity;
import dev.orbnoc.service.SnmpCommunityMigration;
import dev.orbnoc.support.IntegrationTestBase;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class SnmpSecretIT extends IntegrationTestBase {

    @Autowired SnmpCommunity communities;
    @Autowired SnmpCommunityMigration migration;

    private String stored() {
        return jdbc.queryForObject("SELECT keyword FROM devices", String.class);
    }

    private long id() {
        return jdbc.queryForObject("SELECT id FROM devices", Long.class);
    }

    @Test
    void comunidadeFicaCifradaENaoVoltaNaApi() throws Exception {
        createUser("ana", SENHA, "user");
        var ana = loginAs("ana", SENHA);
        postAs(ana, "/api/devices", Map.of("name", "sw", "ip", "10.0.0.9", "check_type", "snmp", "keyword", "segredo"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.keyword").doesNotExist());
        String sealed = stored();
        assertEquals("segredo", communities.open(sealed));
        assertTrue(!sealed.contains("segredo"));

        patchAs(ana, "/api/devices/" + id(), Map.of("name", "outro"))
                .andExpect(status().isOk());
        assertEquals(sealed, stored(), "editar outro campo preserva a comunidade");

        patchAs(ana, "/api/devices/" + id(), Map.of("check_type", "http"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.keyword").doesNotExist());
        assertEquals(null, stored(), "o segredo não vira palavra-chave HTTP");
    }

    @Test
    void migraComunidadeEmTextoPuro() throws Exception {
        var user = createUser("bia", SENHA, "user");
        jdbc.update("INSERT INTO devices (user_id, name, ip, check_type, keyword) VALUES (?, 's', '10.0.0.8', 'snmp', 'public')",
                user.getId());
        migration.run(null);
        assertEquals("public", communities.open(stored()));
        assertTrue(stored().startsWith("v1."));
    }
}
