package dev.orbnoc.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class ServiceProbesTest {

    private static HttpServer server;
    private static int port;

    @BeforeAll
    static void sobeServidor() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", ex -> reply(ex, 200, "<html>OrbNOC saudavel</html>", null));
        server.createContext("/fora", ex -> reply(ex, 503, "indisponivel", null));
        server.createContext("/mudou", ex -> reply(ex, 302, "", "http://169.254.169.254/"));
        server.start();
        port = server.getAddress().getPort();
    }

    @AfterAll
    static void paraServidor() {
        server.stop(0);
    }

    private static void reply(com.sun.net.httpserver.HttpExchange ex, int status, String body, String location)
            throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        if (location != null) ex.getResponseHeaders().add("Location", location);
        ex.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        if (bytes.length > 0) ex.getResponseBody().write(bytes);
        ex.close();
    }

    private static ProbeResult http(String path, String expected, String keyword) {
        return ServiceProbes.run(new ProbeSpec(
                "http", "localhost", "127.0.0.1", port, path, expected, keyword, null, null, 3));
    }

    @Test
    void httpOkPorPadrao() {
        ProbeResult r = http("/", null, null);
        assertTrue(r.ok());
        assertEquals(200, r.httpStatus());
        assertEquals("http", r.method());
        assertNotNull(r.latencyMs());
        assertNull(r.certDaysLeft());
    }

    @Test
    void statusForaDoEsperadoFalhaComOCodigo() {
        ProbeResult r = http("/fora", null, null);
        assertFalse(r.ok());
        assertEquals(503, r.httpStatus());
        assertEquals("HTTP 503", r.error());
    }

    @Test
    void statusEsperadoPersonalizado() {
        assertTrue(http("/fora", "503", null).ok());
        assertFalse(http("/", "201-299", null).ok());
    }

    @Test
    void palavraChave() {
        assertTrue(http("/", "200", "saudavel").ok());
        ProbeResult r = http("/", "200", "inexistente");
        assertFalse(r.ok());
        assertEquals("palavra-chave não encontrada", r.error());
        assertEquals(200, r.httpStatus());
    }

    @Test
    void redirecionamentoNaoEhSeguido() {
        ProbeResult r = http("/mudou", "200", null);
        assertFalse(r.ok());
        assertEquals(302, r.httpStatus());
        assertTrue(http("/mudou", null, null).ok()); // 302 está em 200-399
    }

    @Test
    void caminhoComInjecaoDeCabecalhoEhRecusado() {
        ProbeResult r = http("/x HTTP/1.1\r\nX-Evil: 1", null, null);
        assertFalse(r.ok());
        assertEquals("caminho inválido", r.error());
    }

    @Test
    void portaFechadaFalhaComMensagemClara() throws IOException {
        int livre;
        try (var s = new java.net.ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            livre = s.getLocalPort();
        }
        ProbeResult r = ServiceProbes.run(new ProbeSpec(
                "http", "localhost", "127.0.0.1", livre, "/", null, null, null, null, 2));
        assertFalse(r.ok());
        assertEquals("conexão recusada", r.error());
    }

    @Test
    void validaEspecificacaoDeStatus() {
        assertTrue(ServiceProbes.validStatusSpec("200"));
        assertTrue(ServiceProbes.validStatusSpec("200-299,301,404"));
        assertFalse(ServiceProbes.validStatusSpec(""));
        assertFalse(ServiceProbes.validStatusSpec("99"));
        assertFalse(ServiceProbes.validStatusSpec("600"));
        assertFalse(ServiceProbes.validStatusSpec("300-200"));
        assertFalse(ServiceProbes.validStatusSpec("2xx"));
        assertTrue(ServiceProbes.statusMatches(null, 204));
        assertFalse(ServiceProbes.statusMatches(null, 404));
        assertTrue(ServiceProbes.statusMatches("404,500-503", 502));
    }

    @Test
    void validaCaminho() {
        assertTrue(ServiceProbes.validPath("/"));
        assertTrue(ServiceProbes.validPath("/saude?x=1&y=2"));
        assertFalse(ServiceProbes.validPath("saude"));
        assertFalse(ServiceProbes.validPath("/com espaco"));
        assertFalse(ServiceProbes.validPath("/a\r\nb"));
        assertFalse(ServiceProbes.validPath(null));
    }

    @Test
    void statusCodeDaPrimeiraLinha() {
        assertEquals(200, ServiceProbes.statusCode("HTTP/1.1 200 OK\r\nA: b\r\n\r\n"));
        assertEquals(404, ServiceProbes.statusCode("HTTP/1.0 404\r\n\r\n"));
        assertNull(ServiceProbes.statusCode("SSH-2.0-OpenSSH\r\n\r\n"));
        assertNull(ServiceProbes.statusCode("HTTP/1.1 abc\r\n\r\n"));
    }

    @Test
    void valorEsperadoNoDns() {
        assertTrue(ServiceProbes.matchesExpected("A", List.of("203.0.113.7"), "203.0.113.7"));
        assertTrue(ServiceProbes.matchesExpected("CNAME", List.of("alvo.exemplo.com"), "ALVO.exemplo.com."));
        assertFalse(ServiceProbes.matchesExpected("A", List.of("203.0.113.7"), "203.0.113"));
        assertTrue(ServiceProbes.matchesExpected("TXT", List.of("v=spf1 include:_spf.exemplo.com ~all"), "v=spf1"));
    }

    @Test
    void tipoDeRegistroDnsInvalido() {
        ProbeResult r = ServiceProbes.run(new ProbeSpec("dns", "exemplo.com", null, null, null, null, null, "XYZ", null, 2));
        assertFalse(r.ok());
        assertEquals("tipo de registro não suportado", r.error());
    }

    @Test
    void identificaTiposAvancados() {
        for (String t : List.of("http", "https", "ssl", "dns")) assertTrue(ProbeSpec.isAdvanced(t));
        for (String t : List.of("icmp", "tcp")) assertFalse(ProbeSpec.isAdvanced(t));
    }
}
