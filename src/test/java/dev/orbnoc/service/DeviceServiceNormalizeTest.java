package dev.orbnoc.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.orbnoc.domain.Device;
import dev.orbnoc.web.api.ApiException;
import org.junit.jupiter.api.Test;

class DeviceServiceNormalizeTest {

    private static Device device(String type) {
        Device d = new Device();
        d.setCheckType(type);
        return d;
    }

    @Test
    void httpGanhaCaminhoPadraoELimpaOQueNaoEhDele() {
        Device d = device("http");
        d.setDnsExpected("x");
        d.setCertWarnDays(10);
        DeviceService.normalize(d);
        assertEquals("/", d.getHttpPath());
        assertNull(d.getDnsExpected());
        assertNull(d.getCertWarnDays());
    }

    @Test
    void httpsMantemOAvisoDeCertificadoOpcional() {
        Device d = device("https");
        DeviceService.normalize(d);
        assertNull(d.getCertWarnDays());
        d.setCertWarnDays(30);
        DeviceService.normalize(d);
        assertEquals(30, d.getCertWarnDays());
    }

    @Test
    void sslAvisaComQuatorzeDiasPorPadrao() {
        Device d = device("ssl");
        DeviceService.normalize(d);
        assertEquals(14, d.getCertWarnDays());
        assertNull(d.getHttpPath());
    }

    @Test
    void icmpEDnsNaoTemPorta() {
        Device icmp = device("icmp");
        icmp.setPort(443);
        icmp.setKeyword("x");
        DeviceService.normalize(icmp);
        assertNull(icmp.getPort());
        assertNull(icmp.getKeyword());

        Device dns = device("dns");
        dns.setPort(53);
        DeviceService.normalize(dns);
        assertNull(dns.getPort());
        assertEquals("A", dns.getDnsRecordType());
    }

    @Test
    void tcpExigePorta() {
        assertThrows(ApiException.class, () -> DeviceService.normalize(device("tcp")));
        Device ok = device("tcp");
        ok.setPort(22);
        DeviceService.normalize(ok);
        assertEquals(22, ok.getPort());
    }

    @Test
    void dnsNormalizaOTipoDeRegistro() {
        Device d = device("dns");
        d.setDnsRecordType(" mx ");
        DeviceService.normalize(d);
        assertEquals("MX", d.getDnsRecordType());
        d.setDnsRecordType("XYZ");
        assertThrows(ApiException.class, () -> DeviceService.normalize(d));
    }

    @Test
    void rejeitaCaminhoEStatusInvalidos() {
        Device a = device("http");
        a.setHttpPath("sem-barra");
        assertThrows(ApiException.class, () -> DeviceService.normalize(a));
        Device b = device("http");
        b.setExpectedStatus("700");
        assertThrows(ApiException.class, () -> DeviceService.normalize(b));
        Device c = device("https");
        c.setCertWarnDays(400);
        assertThrows(ApiException.class, () -> DeviceService.normalize(c));
        assertFalse(c.isCertAlerted());
    }
}
