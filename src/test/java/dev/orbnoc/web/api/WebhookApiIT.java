package dev.orbnoc.web.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.orbnoc.support.IntegrationTestBase;
import jakarta.servlet.http.Cookie;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Webhook de alertas: só o que não depende de rede (validação, estado e segredo cifrado). */
class WebhookApiIT extends IntegrationTestBase {

    private Cookie ana;

    @BeforeEach
    void usuario() throws Exception {
        createUser("ana", SENHA, "user");
        ana = loginAs("ana", SENHA);
    }

    @Test
    void comecaDesativado() throws Exception {
        getAs(ana, "/api/alerts/webhook")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false))
                .andExpect(jsonPath("$.url_set").value(false))
                .andExpect(jsonPath("$.flavor").value("generic"));
    }

    @Test
    void exigeAutenticacao() throws Exception {
        getAs(null, "/api/alerts/webhook").andExpect(status().isUnauthorized());
    }

    @Test
    void validaAntesDeQualquerChamadaExterna() throws Exception {
        putAs(ana, "/api/alerts/webhook", Map.of()).andExpect(status().isUnprocessableEntity());
        putAs(ana, "/api/alerts/webhook", Map.of("enabled", true))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.detail").value("Informe a URL do webhook para ativar"));
        putAs(ana, "/api/alerts/webhook", Map.of("enabled", false, "url", "ftp://exemplo.com/hook"))
                .andExpect(status().isUnprocessableEntity());
        putAs(ana, "/api/alerts/webhook", Map.of("enabled", false, "url", "https://exemplo.com/hook", "flavor", "teams"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.detail").value("Formato: slack, discord ou generic"));
    }

    @Test
    void recusaDestinoQueApontaParaOProprioServidor() throws Exception {
        putAs(ana, "/api/alerts/webhook", Map.of("enabled", false, "url", "https://127.0.0.1/hook"))
                .andExpect(status().isUnprocessableEntity());
        putAs(ana, "/api/alerts/webhook", Map.of("enabled", false, "url", "http://169.254.169.254/latest"))
                .andExpect(status().isUnprocessableEntity());
        assertEquals(0, contar("SELECT count(*) FROM notification_channels"));
    }

    @Test
    void guardaAUrlCifradaENuncaADevolve() throws Exception {
        String segredo = "https://10.0.0.50/services/T000/B000/segredo-xyz";
        putAs(ana, "/api/alerts/webhook", Map.of("enabled", false, "url", segredo, "flavor", "slack"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.url_set").value(true))
                .andExpect(jsonPath("$.flavor").value("slack"))
                .andExpect(jsonPath("$.url").doesNotExist());

        String guardado = jdbc.queryForObject(
                "SELECT secret_encrypted FROM notification_channels WHERE kind = 'webhook'", String.class);
        assertEquals(false, guardado.contains("segredo-xyz"));

        deleteAs(ana, "/api/alerts/webhook").andExpect(status().isOk());
        assertEquals(0, contar("SELECT count(*) FROM notification_channels"));
    }

    private long contar(String sql) {
        Long n = jdbc.queryForObject(sql, Long.class);
        return n == null ? 0 : n;
    }
}
