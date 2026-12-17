package dev.orbnoc.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import dev.orbnoc.domain.Device;
import dev.orbnoc.domain.User;
import dev.orbnoc.repo.EventRepository;
import dev.orbnoc.support.IntegrationTestBase;
import dev.orbnoc.web.api.Dto;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Fila de notificações contra o banco real: o evento nasce pendente, é reservado, entregue e
 * concluído; reserva, silenciamento, expiração e atomicidade com a transação do evento. Telegram e
 * webhook são simulados (não vão à rede).
 */
class NotificationDispatcherIT extends IntegrationTestBase {

    @Autowired NotificationDispatcher dispatcher;
    @Autowired EventService eventService;
    @Autowired EventRepository events;
    @Autowired DeviceService deviceService;
    @Autowired TransactionTemplate tx;

    @MockitoBean Notifier notifier;
    @MockitoBean WebhookService webhooks;

    private User dono;
    private Device dispositivo;

    @BeforeEach
    void preparar() {
        dono = createUser("ana", SENHA, "user");
        dispositivo = deviceService.create(
                dono.getId(), new Dto.DeviceCreateIn("roteador", "10.0.0.1", null, "icmp", null, 30, 3, null));
        when(notifier.loadTarget(any(), eq(true))).thenReturn(new Notifier.Target("token", "123"));
    }

    private Long novoEvento(String tipo) {
        return eventService
                .record(dono.getId(), dispositivo.getId(), tipo, "error", "mensagem de teste")
                .getId();
    }

    private boolean pendente(Long id) {
        return Boolean.TRUE.equals(
                jdbc.queryForObject("SELECT notify_pending FROM events WHERE id = ?", Boolean.class, id));
    }

    private boolean concluido(Long id) {
        return Boolean.TRUE.equals(
                jdbc.queryForObject("SELECT notified_at IS NOT NULL FROM events WHERE id = ?", Boolean.class, id));
    }

    @Test
    void eventoNasceNaFilaDeNotificacoes() {
        Long id = novoEvento("offline");

        assertTrue(pendente(id));
        assertFalse(concluido(id));
        assertEquals(1, events.countPendingNotifications());
    }

    @Test
    void entregaAoTelegramEConcluiOEvento() {
        Long id = novoEvento("offline");

        assertEquals(1, dispatcher.dispatchBatch(Instant.now()));

        verify(notifier, times(1)).sendWithRetry(any(), anyString());
        assertFalse(pendente(id));
        assertTrue(concluido(id));
        assertEquals(0, dispatcher.dispatchBatch(Instant.now()), "fila vazia depois da entrega");
    }

    @Test
    void entregaTambemAoWebhook() {
        when(webhooks.loadConfig(any())).thenReturn(new WebhookService.Config("https://hook.example.com/x", "slack"));
        Long id = novoEvento("recovered");

        dispatcher.dispatchBatch(Instant.now());

        verify(webhooks, times(1)).deliver(eq(dono.getId()), any(), any(), any());
        assertTrue(concluido(id));
    }

    @Test
    void semCanalConfiguradoConcluiSemEnviar() {
        when(notifier.loadTarget(any(), eq(true))).thenReturn(null);
        Long id = novoEvento("offline");

        dispatcher.dispatchBatch(Instant.now());

        verify(notifier, never()).sendWithRetry(any(), anyString());
        verify(webhooks, never()).deliver(any(), any(), any(), any());
        assertFalse(pendente(id));
    }

    @Test
    void dispositivoEmManutencaoNaoNotificaMasConclui() {
        jdbc.update("UPDATE devices SET maintenance_until = now() + interval '1 hour' WHERE id = ?", dispositivo.getId());
        Long id = novoEvento("offline");

        dispatcher.dispatchBatch(Instant.now());

        verify(notifier, never()).sendWithRetry(any(), anyString());
        assertFalse(pendente(id));
        assertEquals(1L, events.findByUserIdOrderByCreatedAtDescIdDesc(dono.getId(), 10).size(), "o evento continua registrado");
    }

    @Test
    void eventoMuitoAntigoNaoNotifica() {
        Long id = novoEvento("offline");
        jdbc.update("UPDATE events SET created_at = now() - interval '2 days' WHERE id = ?", id);

        dispatcher.dispatchBatch(Instant.now());

        verify(notifier, never()).sendWithRetry(any(), anyString());
        assertFalse(pendente(id));
    }

    @Test
    void reservaImpedeEntregaDuplicadaEExpiraSozinha() {
        Long id = novoEvento("offline");

        assertEquals(List.of(id), events.claimPendingNotifications(10, 300));
        assertEquals(0, dispatcher.dispatchBatch(Instant.now()), "evento reservado por outro não é entregue de novo");
        verify(notifier, never()).sendWithRetry(any(), anyString());
        assertTrue(pendente(id), "continua pendente: quem reservou ainda não concluiu");

        // Simula a queda de quem reservou: a reserva vence e o evento volta para a fila.
        jdbc.update("UPDATE events SET notify_lease_until = now() - interval '1 second' WHERE id = ?", id);

        assertEquals(1, dispatcher.dispatchBatch(Instant.now()));
        verify(notifier, times(1)).sendWithRetry(any(), anyString());
        assertFalse(pendente(id));
    }

    @Test
    void carregaODestinoUmaVezPorUsuarioNoLote() {
        novoEvento("offline");
        novoEvento("recovered");
        novoEvento("sla_breach");

        assertEquals(3, dispatcher.dispatchBatch(Instant.now()));

        verify(notifier, times(1)).loadTarget(any(), eq(true));
        verify(notifier, times(3)).sendWithRetry(any(), anyString());
    }

    @Test
    void eventoDesfeitoPelaTransacaoNaoViraNotificacao() {
        tx.executeWithoutResult(status -> {
            novoEvento("offline");
            status.setRollbackOnly();
        });

        assertEquals(0, events.countPendingNotifications());
        assertEquals(0, dispatcher.dispatchBatch(Instant.now()));
        verify(notifier, never()).sendWithRetry(any(), anyString());
    }

    @Test
    void dispatchAsyncEsvaziaAFilaEmSegundoPlano() throws InterruptedException {
        novoEvento("offline");
        novoEvento("recovered");

        dispatcher.dispatchAsync();

        long limite = System.currentTimeMillis() + 5_000;
        while (events.countPendingNotifications() > 0 && System.currentTimeMillis() < limite) {
            Thread.sleep(50);
        }
        assertEquals(0, events.countPendingNotifications());
        verify(notifier, times(2)).sendWithRetry(any(), anyString());
    }
}
