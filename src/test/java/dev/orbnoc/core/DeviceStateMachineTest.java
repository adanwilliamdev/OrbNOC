package dev.orbnoc.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.orbnoc.core.DeviceStateMachine.Transition;
import dev.orbnoc.domain.Device;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

class DeviceStateMachineTest {

    private static final ProbeResult OK = new ProbeResult(true, 20.0, "icmp", null, null);
    private static final ProbeResult FAIL = ProbeResult.fail("icmp", null, "timeout");
    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

    private static Device device(String status) {
        Device d = new Device();
        d.setName("d");
        d.setIp("10.0.0.1");
        d.setStatus(status);
        return d;
    }

    private static List<String> kinds(List<Transition> transitions) {
        return transitions.stream().map(Transition::kind).toList();
    }

    @Test
    void desconhecidoParaOnlineNaoAlerta() {
        Device d = device("unknown");
        assertTrue(DeviceStateMachine.apply(d, OK, List.of(), NOW).isEmpty());
        assertEquals("online", d.getStatus());
        assertEquals(20.0, d.getLatency());
        assertEquals(NOW, d.getLastStatusChange());
    }

    @Test
    void perdaIsoladaNaoDerrubaOHost() {
        Device d = device("online");
        assertTrue(DeviceStateMachine.apply(d, FAIL, List.of(20.0), NOW).isEmpty());
        assertEquals("online", d.getStatus());
        assertEquals(1, d.getConsecutiveFailures());
        assertNull(d.getLatency());
        assertEquals("timeout", d.getLastError());
    }

    @Test
    void ficaOfflineAposTresFalhasSeguidasUmaSoVez() {
        Device d = device("online");
        List<Transition> all = new ArrayList<>();
        for (int i = 0; i < 5; i++) all.addAll(DeviceStateMachine.apply(d, FAIL, List.of(), NOW));
        assertEquals(List.of("offline"), kinds(all));
        assertEquals("offline", d.getStatus());
    }

    @Test
    void contadorZeraNoSucesso() {
        Device d = device("online");
        DeviceStateMachine.apply(d, FAIL, List.of(), NOW);
        DeviceStateMachine.apply(d, FAIL, List.of(), NOW);
        DeviceStateMachine.apply(d, OK, List.of(), NOW);
        assertEquals(0, d.getConsecutiveFailures());
        DeviceStateMachine.apply(d, FAIL, List.of(), NOW);
        assertEquals("online", d.getStatus());
    }

    @Test
    void recuperacaoExigeDoisSucessosSeguidos() {
        Device d = device("offline");
        d.setConsecutiveFailures(7);
        List<Double> recent = new ArrayList<>();
        recent.add(null);
        recent.add(null);
        // primeiro sucesso: ainda offline (evita "recuperou" a cada resposta isolada)
        assertTrue(DeviceStateMachine.apply(d, OK, recent, NOW).isEmpty());
        assertEquals("offline", d.getStatus());
        assertEquals(0, d.getConsecutiveFailures());
        recent.add(20.0);
        List<Transition> out = DeviceStateMachine.apply(d, OK, recent, NOW);
        assertEquals(List.of("recovered"), kinds(out));
        assertEquals("online", d.getStatus());
    }

    @Test
    void sucessoIsoladoSeguidoDeFalhaNaoRecupera() {
        Device d = device("offline");
        List<Double> recent = new ArrayList<>();
        recent.add(20.0);
        recent.add(null); // houve falha depois do último sucesso
        assertTrue(DeviceStateMachine.apply(d, OK, recent, NOW).isEmpty());
        assertEquals("offline", d.getStatus());
    }

    @Test
    void limiteConfiguravel() {
        Device d = device("online");
        d.setFailureThreshold(1);
        assertEquals(List.of("offline"), kinds(DeviceStateMachine.apply(d, FAIL, List.of(), NOW)));
    }

    @Test
    void violacaoDeSlaExigeConfirmacaoEAvisaUmaVezEDepoisNormaliza() {
        Device d = device("online");
        d.setSlaThresholdMs(50);
        ProbeResult slow = new ProbeResult(true, 120.0, "icmp", null, null);
        ProbeResult fast = new ProbeResult(true, 30.0, "icmp", null, null);
        List<Double> history = new ArrayList<>();
        // uma amostra alta isolada não alerta (anti-flapping)
        assertTrue(DeviceStateMachine.apply(d, slow, history, NOW).isEmpty());
        history.add(120.0);
        assertEquals(List.of("sla_breach"), kinds(DeviceStateMachine.apply(d, slow, history, NOW)));
        history.add(120.0);
        assertTrue(DeviceStateMachine.apply(d, slow, history, NOW).isEmpty());
        history.add(120.0);
        // uma amostra boa isolada não normaliza
        assertTrue(DeviceStateMachine.apply(d, fast, history, NOW).isEmpty());
        history.add(30.0);
        assertEquals(List.of("sla_recovered"), kinds(DeviceStateMachine.apply(d, fast, history, NOW)));
        assertFalse(d.isSlaBreached());
    }

    @Test
    void latenciaPertoDoLimiteNaoNormalizaPorHisterese() {
        Device d = device("online");
        d.setSlaThresholdMs(50);
        d.setSlaBreached(true);
        ProbeResult edge = new ProbeResult(true, 48.0, "icmp", null, null); // abaixo de 50, acima de 45 (90%)
        List<Double> history = new ArrayList<>(List.of(48.0, 48.0));
        assertTrue(DeviceStateMachine.apply(d, edge, history, NOW).isEmpty());
        assertTrue(d.isSlaBreached());
    }

    @Test
    void latenciaZeroEAmostraValida() {
        Device d = device("online");
        d.setSlaThresholdMs(50);
        DeviceStateMachine.apply(d, new ProbeResult(true, 0.0, "icmp", null, null), List.of(), NOW);
        assertEquals(0.0, d.getLatency());
        assertEquals(0.0, d.getAvgLatency());
    }

    @Test
    void estatisticasDeJanela() {
        List<Double> samples = new ArrayList<>(List.of(10.0));
        samples.add(null);
        samples.add(30.0);
        samples.add(20.0);
        Stats.WindowStats s = Stats.windowStats(samples);
        assertEquals(25.0, s.packetLoss());
        assertEquals(10.0, s.minLatency());
        assertEquals(30.0, s.maxLatency());
        assertEquals(20.0, s.avgLatency());
        assertEquals(15.0, s.jitter()); // |30-10|=20 e |20-30|=10 -> 15
        assertNull(Stats.windowStats(List.of()).avgLatency());
        assertEquals(100.0, Stats.windowStats(Collections.nCopies(2, null)).packetLoss());
        assertEquals(0.0, Stats.jitterMs(List.of(5.0)));
    }

    @Test
    void janelaLimitadaADez() {
        Device d = device("online");
        List<Double> recent = new ArrayList<>(Collections.nCopies(30, 1.0));
        DeviceStateMachine.apply(d, OK, recent, NOW.plusSeconds(1));
        assertNotNull(d.getAvgLatency());
        assertTrue(d.getAvgLatency() > 1.0); // só as últimas 10 entram
    }

    // ---- certificado -------------------------------------------------------------------------------

    private static ProbeResult cert(int days) {
        return new ProbeResult(true, 30.0, "ssl", 443, null, null, days);
    }

    private static Device sslDevice(Integer warnDays) {
        Device d = device("online");
        d.setCheckType("ssl");
        d.setCertWarnDays(warnDays);
        return d;
    }

    @Test
    void certificadoPertoDeVencerAlertaUmaSoVez() {
        Device d = sslDevice(14);
        List<Transition> all = new ArrayList<>();
        all.addAll(DeviceStateMachine.apply(d, cert(40), List.of(), NOW));
        assertTrue(all.isEmpty());
        all.addAll(DeviceStateMachine.apply(d, cert(10), List.of(), NOW));
        all.addAll(DeviceStateMachine.apply(d, cert(9), List.of(), NOW));
        assertEquals(List.of("cert_expiring"), kinds(all));
        assertEquals("warning", all.get(0).severity());
        assertTrue(d.isCertAlerted());
        assertEquals(9, d.getCertDaysLeft());
    }

    @Test
    void certificadoCriticoSobeParaErro() {
        Device d = sslDevice(14);
        List<Transition> t = DeviceStateMachine.apply(d, cert(3), List.of(), NOW);
        assertEquals("error", t.get(0).severity());
    }

    @Test
    void certificadoRenovadoFechaOAlerta() {
        Device d = sslDevice(14);
        DeviceStateMachine.apply(d, cert(5), List.of(), NOW);
        List<Transition> t = DeviceStateMachine.apply(d, cert(89), List.of(), NOW);
        assertEquals(List.of("cert_renewed"), kinds(t));
        assertFalse(d.isCertAlerted());
    }

    @Test
    void semLimiteConfiguradoNaoAlertaMasGuardaOsDias() {
        Device d = sslDevice(null);
        assertTrue(DeviceStateMachine.apply(d, cert(2), List.of(), NOW).isEmpty());
        assertEquals(2, d.getCertDaysLeft());
    }

    @Test
    void sondaQueNaoLeuOCertificadoMantemOEstadoDoAlerta() {
        Device d = sslDevice(14);
        DeviceStateMachine.apply(d, cert(5), List.of(), NOW);
        assertTrue(DeviceStateMachine.apply(d, FAIL, List.of(), NOW).isEmpty());
        assertTrue(d.isCertAlerted());
        assertEquals(5, d.getCertDaysLeft());
    }

    @Test
    void guardaOUltimoStatusHttp() {
        Device d = device("online");
        d.setCheckType("http");
        DeviceStateMachine.apply(d, new ProbeResult(false, null, "http", 80, "HTTP 503", 503, null), List.of(), NOW);
        assertEquals(503, d.getLastHttpStatus());
        assertEquals("HTTP 503", d.getLastError());
    }
}
