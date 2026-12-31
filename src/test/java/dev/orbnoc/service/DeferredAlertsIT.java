package dev.orbnoc.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.orbnoc.domain.Device;
import dev.orbnoc.domain.User;
import dev.orbnoc.repo.DeviceRepository;
import dev.orbnoc.support.IntegrationTestBase;
import dev.orbnoc.web.api.Dto;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** Quedas silenciadas que persistem, nova checagem rápida e SLA sem manutenção. */
class DeferredAlertsIT extends IntegrationTestBase {

    @Autowired DeferredAlerts deferred;
    @Autowired NotificationDispatcher dispatcher;
    @Autowired EventService events;
    @Autowired DeviceService devices;
    @Autowired DeviceRepository deviceRepository;
    @Autowired SlaService sla;

    @MockitoBean Notifier notifier;
    @MockitoBean WebhookService webhooks;

    private User dono;

    @BeforeEach
    void preparar() {
        dono = createUser("ana", SENHA, "user");
    }

    private Device criar(String nome, String ip) {
        return devices.create(dono.getId(), new Dto.DeviceCreateIn(nome, ip, null, "icmp", null, 30, 3, null));
    }

    private void cair(Device d) {
        jdbc.update("UPDATE devices SET status = 'offline', consecutive_failures = 3 WHERE id = ?", d.getId());
        events.record(dono.getId(), d.getId(), "offline", "error", "caiu");
        dispatcher.dispatchBatch(Instant.now());
    }

    private long quedas(Device d) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM events WHERE device_id = ? AND kind = 'offline'", Long.class, d.getId());
    }

    /** Primeira passagem marca o fim do silêncio; a segunda, após a carência, decide. */
    private void passarCarencia(Device d) {
        Instant agora = Instant.now();
        deferred.release(agora);
        jdbc.update("UPDATE devices SET last_check = now() + interval '60 seconds' WHERE id = ?", d.getId());
        deferred.release(agora.plusSeconds(120));
        deferred.release(agora.plusSeconds(240)); // não repete
    }

    @Test
    void quedaQueSobreviveAManutencaoAvisaUmaVez() {
        Device d = criar("roteador", "10.0.0.1");
        jdbc.update("UPDATE devices SET maintenance_until = now() + interval '1 hour' WHERE id = ?", d.getId());
        cair(d);
        passarCarencia(d);
        assertEquals(1, quedas(d));

        jdbc.update("UPDATE devices SET maintenance_until = NULL WHERE id = ?", d.getId());
        passarCarencia(d);
        assertEquals(2, quedas(d));
    }

    @Test
    void filhoQueNaoVoltaDepoisDoPaiGeraAlerta() {
        Device pai = criar("switch", "10.0.0.1");
        Device filho = criar("camera", "10.0.0.2");
        jdbc.update("UPDATE devices SET parent_id = ? WHERE id = ?", pai.getId(), filho.getId());
        jdbc.update("UPDATE devices SET status = 'offline' WHERE id = ?", pai.getId());
        cair(filho);
        passarCarencia(filho);
        assertEquals(1, quedas(filho));

        jdbc.update("UPDATE devices SET status = 'online' WHERE id = ?", pai.getId());
        passarCarencia(filho);
        assertEquals(2, quedas(filho));
    }

    @Test
    void falhaAindaNaoConfirmadaEhRechecadaEmCincoSegundos() {
        Device d = criar("roteador", "10.0.0.1");
        jdbc.update("UPDATE devices SET last_check = now(), consecutive_failures = 1 WHERE id = ?", d.getId());
        assertEquals(1, deviceRepository.findDue(Instant.now().plusSeconds(7), 1.0).size());
        jdbc.update("UPDATE devices SET consecutive_failures = 0 WHERE id = ?", d.getId());
        assertEquals(0, deviceRepository.findDue(Instant.now().plusSeconds(7), 1.0).size());
    }

    @Test
    void amostraEmManutencaoNaoContaNoSla() {
        Device d = criar("roteador", "10.0.0.1");
        jdbc.update("INSERT INTO metrics (device_id, recorded_at, ok, maintenance) "
                + "VALUES (?, now(), TRUE, FALSE), (?, now(), FALSE, TRUE)", d.getId(), d.getId());
        sla.rollupRecent(Instant.now());
        assertEquals(100.0, sla.byDevice(java.util.List.of(d.getId()), "24h").get(d.getId()).uptimePct());
    }
}
