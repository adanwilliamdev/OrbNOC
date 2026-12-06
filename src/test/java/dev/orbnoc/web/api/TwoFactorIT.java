package dev.orbnoc.web.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import dev.orbnoc.core.Totp;
import dev.orbnoc.domain.User;
import dev.orbnoc.support.IntegrationTestBase;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;

/** 2FA: anti-replay do TOTP, códigos de recuperação, reset pelo admin e rate limit. */
class TwoFactorIT extends IntegrationTestBase {

    /** Usuário com 2FA ativo: segredo, códigos de recuperação e a sessão emitida pelo enable. */
    private record Ativado(String segredo, List<String> codigos, Cookie sessao, Instant instante) {}

    private Ativado ativar(String username) throws Exception {
        Cookie sessao = loginAs(username, SENHA);
        String setup = postAs(sessao, "/api/auth/2fa/setup", Map.of())
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String segredo = JsonPath.read(setup, "$.secret");
        Instant agora = Instant.now();
        var resposta = postAs(sessao, "/api/auth/2fa/enable", Map.of("code", Totp.code(segredo, agora)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recovery_codes.length()").value(10))
                .andReturn()
                .getResponse();
        List<String> codigos = JsonPath.read(resposta.getContentAsString(), "$.recovery_codes");
        String setCookie = resposta.getHeader(HttpHeaders.SET_COOKIE);
        String par = setCookie.split(";", 2)[0];
        int igual = par.indexOf('=');
        return new Ativado(
                segredo, codigos, new Cookie(par.substring(0, igual), par.substring(igual + 1)), agora);
    }

    private org.springframework.test.web.servlet.ResultActions login(String username, String codigo) throws Exception {
        Map<String, Object> corpo = codigo == null
                ? Map.of("username", username, "password", SENHA)
                : Map.of("username", username, "password", SENHA, "totp_code", codigo);
        return postAs(null, "/api/auth/login", corpo);
    }

    /** Esquece o último passo aceito, para o teste poder reusar códigos do mesmo instante. */
    private void liberarPassos() {
        jdbc.update("UPDATE users SET totp_last_step = NULL");
    }

    // ---- anti-replay ------------------------------------------------------------------------------

    @Test
    void omesmoCodigoTotpNaoValeDuasVezes() throws Exception {
        createUser("ana", SENHA, "user");
        Ativado a = ativar("ana");

        // o código gasto no enable (passo atual) já foi consumido
        login("ana", Totp.code(a.segredo(), a.instante()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("Código de verificação inválido"));

        String proximo = Totp.code(a.segredo(), a.instante().plusSeconds(30));
        login("ana", proximo).andExpect(status().isOk());
        login("ana", proximo).andExpect(status().isUnauthorized()); // replay do mesmo código
    }

    @Test
    void codigoDeUmPassoAnteriorAoUltimoAceitoTambemEhRecusado() throws Exception {
        createUser("ana", SENHA, "user");
        Ativado a = ativar("ana");
        login("ana", Totp.code(a.segredo(), a.instante().plusSeconds(30))).andExpect(status().isOk());
        // passo anterior ao último aceito: dentro da janela de ±30 s, mas já "para trás"
        login("ana", Totp.code(a.segredo(), a.instante().minusSeconds(30))).andExpect(status().isUnauthorized());
    }

    // ---- códigos de recuperação -------------------------------------------------------------------

    @Test
    void codigoDeRecuperacaoEntraUmaVezSo() throws Exception {
        createUser("ana", SENHA, "user");
        Ativado a = ativar("ana");

        // formato livre: minúsculas e sem hífens também servem
        login("ana", a.codigos().get(0).toLowerCase().replace("-", "")).andExpect(status().isOk());
        login("ana", a.codigos().get(0)).andExpect(status().isUnauthorized());
        login("ana", a.codigos().get(1)).andExpect(status().isOk());

        assertEquals(8L, jdbc.queryForObject(
                "SELECT count(*) FROM user_recovery_codes WHERE used_at IS NULL", Long.class));
        assertEquals(2L, jdbc.queryForObject(
                "SELECT count(*) FROM access_logs WHERE action = 'totp_recovery_used'", Long.class));
    }

    @Test
    void bancoGuardaSoOHashDosCodigos() throws Exception {
        createUser("ana", SENHA, "user");
        Ativado a = ativar("ana");
        List<String> hashes = jdbc.queryForList("SELECT code_hash FROM user_recovery_codes", String.class);
        assertEquals(10, hashes.size());
        for (String codigo : a.codigos()) {
            assertFalse(hashes.contains(codigo));
            assertFalse(hashes.contains(codigo.replace("-", "")));
        }
    }

    @Test
    void gerarNovosCodigosInvalidaOsAntigos() throws Exception {
        createUser("ana", SENHA, "user");
        Ativado a = ativar("ana");
        liberarPassos();

        postAs(a.sessao(), "/api/auth/2fa/recovery-codes",
                        Map.of("password", "errada123", "code", Totp.code(a.segredo(), a.instante())))
                .andExpect(status().isUnauthorized());

        String corpo = postAs(a.sessao(), "/api/auth/2fa/recovery-codes",
                        Map.of("password", SENHA, "code", Totp.code(a.segredo(), a.instante())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recovery_codes.length()").value(10))
                .andReturn()
                .getResponse()
                .getContentAsString();
        List<String> novos = JsonPath.read(corpo, "$.recovery_codes");

        login("ana", a.codigos().get(0)).andExpect(status().isUnauthorized());
        login("ana", novos.get(0)).andExpect(status().isOk());
    }

    @Test
    void desativarComCodigoDeRecuperacaoLimpaTudo() throws Exception {
        createUser("ana", SENHA, "user");
        Ativado a = ativar("ana");

        postAs(a.sessao(), "/api/auth/2fa/disable", Map.of("password", SENHA, "code", a.codigos().get(0)))
                .andExpect(status().isOk());

        login("ana", null).andExpect(status().isOk());
        assertEquals(0L, jdbc.queryForObject("SELECT count(*) FROM user_recovery_codes", Long.class));
        assertEquals(false, jdbc.queryForObject("SELECT totp_enabled FROM users", Boolean.class));
        assertNull(jdbc.queryForObject("SELECT totp_last_step FROM users", Long.class));
    }

    @Test
    void ativarDeNovoComOFatorJaAtivoEhRecusado() throws Exception {
        createUser("ana", SENHA, "user");
        Ativado a = ativar("ana");
        postAs(a.sessao(), "/api/auth/2fa/enable", Map.of("code", Totp.code(a.segredo(), a.instante())))
                .andExpect(status().isUnprocessableEntity());
    }

    // ---- admin reseta o 2FA de outro usuário --------------------------------------------------------

    @Test
    void adminResetaOFatorDeQuemPerdeuOCelular() throws Exception {
        createUser("admin", SENHA, "admin");
        User ana = createUser("ana", SENHA, "user");
        Ativado a = ativar("ana");
        login("ana", null).andExpect(status().isUnauthorized()); // trancada: sem o código
        Cookie admin = loginAs("admin", SENHA);

        deleteAs(admin, "/api/users/" + ana.getId() + "/2fa").andExpect(status().isOk());

        getAs(a.sessao(), "/api/auth/me").andExpect(status().isUnauthorized()); // sessões dela caíram
        login("ana", null).andExpect(status().isOk());
        assertEquals(0L, jdbc.queryForObject("SELECT count(*) FROM user_recovery_codes", Long.class));
        assertEquals(1L, jdbc.queryForObject(
                "SELECT count(*) FROM access_logs WHERE action = 'admin.user_2fa_reset'", Long.class));
    }

    @Test
    void resetDeFatorExigeAdminENaoVaiNaPropriaContaNemEmQuemNaoTem() throws Exception {
        User admin = createUser("admin", SENHA, "admin");
        User ana = createUser("ana", SENHA, "user");
        createUser("bia", SENHA, "user");
        ativar("ana");

        Cookie sessaoBia = loginAs("bia", SENHA);
        deleteAs(sessaoBia, "/api/users/" + ana.getId() + "/2fa").andExpect(status().isForbidden());

        ativar("admin");
        // admin com 2FA: a sessão nova vem do enable; o reset da própria conta é recusado
        Cookie sessaoAdmin = ativarSessao("admin");
        deleteAs(sessaoAdmin, "/api/users/" + admin.getId() + "/2fa").andExpect(status().isConflict());

        User bia = users.reload(jdbc.queryForObject("SELECT id FROM users WHERE username = 'bia'", Long.class));
        deleteAs(sessaoAdmin, "/api/users/" + bia.getId() + "/2fa").andExpect(status().isUnprocessableEntity());
    }

    /** Sessão de um admin que já tem 2FA, entrando com um código de recuperação do banco liberado para o teste. */
    private Cookie ativarSessao(String username) throws Exception {
        // reinicia o 2FA do teste: gera um conjunto de códigos conhecido e entra com um deles
        liberarPassos();
        jdbc.update("DELETE FROM user_recovery_codes");
        String codigo = "ABCD-EFGH-JKLM-NPQR";
        jdbc.update(
                "INSERT INTO user_recovery_codes (user_id, code_hash) "
                        + "SELECT id, ? FROM users WHERE username = ?",
                dev.orbnoc.core.RecoveryCodes.hash(dev.orbnoc.core.RecoveryCodes.normalize(codigo)),
                username);
        String setCookie = login(username, codigo)
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getHeader(HttpHeaders.SET_COOKIE);
        String par = setCookie.split(";", 2)[0];
        int igual = par.indexOf('=');
        return new Cookie(par.substring(0, igual), par.substring(igual + 1));
    }

    // ---- rate limit de enable/disable ---------------------------------------------------------------

    @Test
    void enableTemRateLimitPorUsuario() throws Exception {
        createUser("ana", SENHA, "user");
        Cookie sessao = loginAs("ana", SENHA);
        postAs(sessao, "/api/auth/2fa/setup", Map.of()).andExpect(status().isOk());

        for (int i = 0; i < props.loginMaxAttempts(); i++) {
            postAs(sessao, "/api/auth/2fa/enable", Map.of("code", "000000")).andExpect(status().isUnprocessableEntity());
        }
        postAs(sessao, "/api/auth/2fa/enable", Map.of("code", "000000")).andExpect(status().isTooManyRequests());
    }

    @Test
    void disableTemRateLimitPorUsuario() throws Exception {
        createUser("ana", SENHA, "user");
        Ativado a = ativar("ana");
        for (int i = 0; i < props.loginMaxAttempts(); i++) {
            postAs(a.sessao(), "/api/auth/2fa/disable", Map.of("password", SENHA, "code", "000000"))
                    .andExpect(status().isUnauthorized());
        }
        // bloqueado: nem o código de recuperação correto passa enquanto a janela vale
        postAs(a.sessao(), "/api/auth/2fa/disable", Map.of("password", SENHA, "code", a.codigos().get(0)))
                .andExpect(status().isTooManyRequests());
    }
}
