package dev.orbnoc.web.api;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.orbnoc.domain.User;
import dev.orbnoc.support.IntegrationTestBase;
import jakarta.servlet.http.Cookie;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/** Com o cache de sessão ligado: poupa consultas, mas revogações nesta réplica valem na hora. */
@TestPropertySource(properties = "orbnoc.auth-cache-seconds=30")
class SessionCacheIT extends IntegrationTestBase {

    @Test
    void sessaoEmCacheNaoVaiAoBancoAteSerRevogadaNestaReplica() throws Exception {
        createUser("ana", SENHA, "user");
        Cookie sessao = loginAs("ana", SENHA);
        getAs(sessao, "/api/auth/me").andExpect(status().isOk());

        // some do banco "por fora" (como se outra réplica a tivesse removido): o cache ainda atende
        jdbc.update("DELETE FROM user_sessions");
        getAs(sessao, "/api/auth/me").andExpect(status().isOk());

        // logout nesta réplica esvazia o cache do usuário e a sessão cai na hora
        postAs(sessao, "/api/auth/logout", Map.of()).andExpect(status().isOk());
        getAs(sessao, "/api/auth/me").andExpect(status().isUnauthorized());
    }

    @Test
    void trocaDeSenhaPeloAdminDerrubaNaHoraMesmoComCache() throws Exception {
        createUser("admin", SENHA, "admin");
        User ana = createUser("ana", SENHA, "user");
        Cookie admin = loginAs("admin", SENHA);
        Cookie sessaoAna = loginAs("ana", SENHA);
        getAs(sessaoAna, "/api/auth/me").andExpect(status().isOk()); // entra no cache

        patchAs(admin, "/api/users/" + ana.getId(), Map.of("password", "OutraSenha77")).andExpect(status().isOk());

        getAs(sessaoAna, "/api/auth/me").andExpect(status().isUnauthorized());
    }

    @Test
    void desativarOuRebaixarTambemValeNaHora() throws Exception {
        createUser("admin", SENHA, "admin");
        User bia = createUser("bia", SENHA, "admin");
        Cookie admin = loginAs("admin", SENHA);
        Cookie sessaoBia = loginAs("bia", SENHA);
        getAs(sessaoBia, "/api/users").andExpect(status().isOk()); // admin, em cache

        patchAs(admin, "/api/users/" + bia.getId(), Map.of("role", "user")).andExpect(status().isOk());
        getAs(sessaoBia, "/api/users").andExpect(status().isUnauthorized());
    }

    @Test
    void ativarOFatorDerrubaAsSessoesAnterioresNaHora() throws Exception {
        createUser("ana", SENHA, "user");
        Cookie sessao = loginAs("ana", SENHA);
        getAs(sessao, "/api/auth/me").andExpect(status().isOk());

        String setup = postAs(sessao, "/api/auth/2fa/setup", Map.of())
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String segredo = com.jayway.jsonpath.JsonPath.read(setup, "$.secret");
        postAs(sessao, "/api/auth/2fa/enable",
                        Map.of("code", dev.orbnoc.core.Totp.code(segredo, java.time.Instant.now())))
                .andExpect(status().isOk());

        getAs(sessao, "/api/auth/me").andExpect(status().isUnauthorized());
    }
}
