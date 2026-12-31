package dev.orbnoc.service;

import dev.orbnoc.config.OrbNocProperties;
import dev.orbnoc.core.ProbePipeline;
import dev.orbnoc.core.ProbeResult;
import dev.orbnoc.core.Prober;
import dev.orbnoc.core.RateLimiter;
import dev.orbnoc.domain.Device;
import dev.orbnoc.domain.Event;
import dev.orbnoc.repo.AccessLogRepository;
import dev.orbnoc.repo.DeviceRepository;
import dev.orbnoc.repo.DeviceRepository.DueTarget;
import dev.orbnoc.repo.EventRepository;
import dev.orbnoc.repo.MetricHourlyRepository;
import dev.orbnoc.repo.MetricRepository;
import dev.orbnoc.repo.SessionRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Monitor em segundo plano (dentro do mesmo processo). A cada tick escolhe os dispositivos
 * vencidos (filtro no SQL), sonda em paralelo (limitado por MONITOR_CONCURRENCY), grava o
 * resultado em lote e publica as mudanças em tempo real. As notificações não saem daqui: os eventos
 * entram numa fila no banco, junto com a transação da rodada, e o {@link NotificationDispatcher} as
 * entrega. Também consolida métricas por hora e aplica a retenção (em lotes).
 *
 * <p>As sondas rodam fora da thread do tick e são gravadas em lotes à medida que terminam
 * ({@link ProbePipeline}); um host lento não atrasa os outros nem impede a próxima rodada. Com a
 * concorrência esgotada, o tick é contado em {@code orbnoc_monitor_ticks_skipped}. Com várias
 * réplicas, só a líder ({@link LeaderLock}) executa o monitor.
 */
@Component
public class MonitorWorker {

    private static final Logger log = LoggerFactory.getLogger(MonitorWorker.class);

    record Round(int checked, long durationMillis) {}

    private final OrbNocProperties props;
    private final DeviceRepository devices;
    private final MetricRepository metrics;
    private final MetricHourlyRepository hourly;
    private final EventRepository events;
    private final AccessLogRepository accessLogs;
    private final SessionRepository sessions;
    private final CheckService checks;
    private final SlaService sla;
    private final Prober prober;
    private final RealtimeHub hub;
    private final NotificationDispatcher dispatcher;
    private final ProbeRunner runner;
    private final DeferredAlerts deferred;
    private final LeaderLock leader;
    private final RateLimiter rateLimiter;
    private final TransactionTemplate tx;
    private final Timer roundTimer;
    private final Counter saturatedTicks;

    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "orbnoc-monitor");
        t.setDaemon(true);
        return t;
    });
    private final ExecutorService roundExecutor = Executors.newVirtualThreadPerTaskExecutor();
    private final ProbePipeline<DueTarget> pipeline;
    private volatile Instant lastBeat;
    private volatile Round lastRound = new Round(0, 0);
    private volatile Instant lastRollup = Instant.EPOCH;
    private volatile Instant lastRetention = Instant.EPOCH;
    private volatile Instant lastDetect = Instant.now();

    public MonitorWorker(
            OrbNocProperties props,
            DeviceRepository devices,
            MetricRepository metrics,
            MetricHourlyRepository hourly,
            EventRepository events,
            AccessLogRepository accessLogs,
            SessionRepository sessions,
            CheckService checks,
            SlaService sla,
            Prober prober,
            RealtimeHub hub,
            NotificationDispatcher dispatcher,
            ProbeRunner runner,
            DeferredAlerts deferred,
            LeaderLock leader,
            RateLimiter rateLimiter,
            MeterRegistry meters,
            TransactionTemplate tx) {
        this.props = props;
        this.devices = devices;
        this.metrics = metrics;
        this.hourly = hourly;
        this.events = events;
        this.accessLogs = accessLogs;
        this.sessions = sessions;
        this.checks = checks;
        this.sla = sla;
        this.prober = prober;
        this.hub = hub;
        this.dispatcher = dispatcher;
        this.runner = runner;
        this.deferred = deferred;
        this.leader = leader;
        this.rateLimiter = rateLimiter;
        this.tx = tx;
        this.roundTimer = Timer.builder("orbnoc.monitor.round.duration")
                .description("Duração de cada rodada de checagens")
                .publishPercentileHistogram()
                .register(meters);
        // Nome mantido para não quebrar painéis e alertas existentes.
        this.saturatedTicks = Counter.builder("orbnoc.monitor.ticks.skipped")
                .description("Ticks em que havia sondas esperando vaga (concorrência esgotada)")
                .register(meters);
        this.pipeline = new ProbePipeline<>(props.monitorConcurrency(), 200, 500, DueTarget::id);
    }

    @EventListener(ApplicationReadyEvent.class)
    void start() {
        prober.detect();
        if (!props.workerEnabled()) {
            log.info("Monitor desativado (WORKER_ENABLED=false)");
            return;
        }
        long tickMillis = Math.max(100, (long) (props.workerTickSeconds() * 1000));
        scheduler.scheduleWithFixedDelay(this::tick, 1000, tickMillis, TimeUnit.MILLISECONDS);
        log.info("Monitor iniciado (tick de {} ms, concorrência {})", tickMillis, props.monitorConcurrency());
    }

    @PreDestroy
    void stop() {
        scheduler.shutdownNow();
        roundExecutor.shutdownNow();
    }

    public boolean enabled() {
        return props.workerEnabled();
    }

    /** Idade do último ciclo concluído, em segundos; {@code null} se ainda não houve. */
    public Long heartbeatAgeSeconds() {
        Instant beat = lastBeat;
        return beat == null ? null : Duration.between(beat, Instant.now()).getSeconds();
    }

    public int lastCheckedCount() {
        return lastRound.checked();
    }

    // ---- ciclo -------------------------------------------------------------------------------------

    private void tick() {
        try {
            Instant now = Instant.now();
            if (leader.isLeader()) {
                startRound();
                deferred.release(now);
                deferred.remind(now);
                dispatcher.dispatchAsync(); // também recolhe o que sobrou de antes de um restart
                if (Duration.between(lastRollup, now).getSeconds() >= 60) {
                    sla.rollupRecent(now);
                    lastRollup = now;
                }
                if (Duration.between(lastRetention, now).toHours() >= 1) {
                    applyRetention(now);
                    lastRetention = now;
                }
            }
            if (prober.icmpMode() == null && Duration.between(lastDetect, now).toHours() >= 1) {
                prober.detect(); // o ambiente pode ter passado a permitir ICMP
                lastDetect = now;
            }
            lastBeat = Instant.now(); // o laço está vivo, mesmo com uma rodada longa em andamento
        } catch (Exception e) {
            log.error("Falha no ciclo do monitor", e);
        }
    }

    /** Dispara os vencidos sem esperar as rodadas anteriores: só ficam de fora os ainda em andamento. */
    private void startRound() {
        if (pipeline.saturated()) saturatedTicks.increment();
        List<DueTarget> claimed = pipeline.claim(() -> devices.findDue(Instant.now(), props.workerTickSeconds()));
        if (claimed.isEmpty()) return;
        roundExecutor.execute(() -> {
            try {
                lastRound = process(claimed, Instant::now);
            } catch (Exception e) {
                log.error("Falha na rodada do monitor", e);
            }
        });
    }

    /** Uma rodada completa e síncrona, com o relógio fixado (testes). */
    Round runRound(Instant now) {
        List<DueTarget> claimed = pipeline.claim(() -> devices.findDue(now, props.workerTickSeconds()));
        return claimed.isEmpty() ? new Round(0, 0) : process(claimed, () -> now);
    }

    private Round process(List<DueTarget> claimed, Supplier<Instant> clock) {
        long started = System.nanoTime();
        pipeline.process(claimed, this::probe, (batch, results) -> save(batch, results, clock.get()));
        long elapsed = System.nanoTime() - started;
        roundTimer.record(elapsed, TimeUnit.NANOSECONDS);
        long millis = elapsed / 1_000_000;
        log.debug("Rodada: {} dispositivos em {} ms", claimed.size(), millis);
        return new Round(claimed.size(), millis);
    }

    /** Grava um lote de resultados, publica as mudanças e acorda o envio de notificações. */
    private void save(List<DueTarget> batch, Map<Long, ProbeResult> results, Instant now) {
        List<Event> created = new ArrayList<>();
        List<Device> touched = new ArrayList<>();
        tx.executeWithoutResult(status -> {
            List<Long> ids = batch.stream().map(DueTarget::id).toList();
            List<Device> loaded = devices.lockByIdInOrderByIdAsc(ids);
            created.addAll(checks.applyAll(loaded, results, now));
            touched.addAll(loaded);
        });

        Set<Long> users = new LinkedHashSet<>();
        for (Device d : touched) users.add(d.getUserId());
        for (Long userId : users) hub.publishDevices(userId);
        for (Event event : created) hub.publishEvent(event);
        dispatcher.dispatchAsync(); // sem esperar o próximo tick
    }

    private ProbeResult probe(DueTarget target) {
        try {
            return runner.run(
                    new ProbeRunner.Target(
                            target.ip(), target.checkType(), target.port(), target.httpPath(), target.expectedStatus(),
                            target.keyword(), target.dnsRecordType(), target.dnsExpected()),
                    target.ownerAdmin());
        } catch (RuntimeException e) {
            log.warn("Erro ao sondar dispositivo {}: {}", target.id(), e.getClass().getSimpleName());
            return ProbeResult.fail(target.checkType(), target.port(), "erro interno na checagem");
        }
    }

    /** Cada tabela é limpa em lotes, fora de uma transação única, para não segurar locks por muito tempo. */
    private void applyRetention(Instant now) {
        int m = metrics.deleteOlderThan(now.minus(Duration.ofDays(props.metricsRetentionDays())));
        int h = hourly.deleteOlderThan(now.minus(Duration.ofDays(props.hourlyRetentionDays())));
        int e = events.deleteOlderThan(now.minus(Duration.ofDays(props.eventsRetentionDays())));
        int a = accessLogs.deleteOlderThan(now.minus(Duration.ofDays(props.accessLogRetentionDays())));
        int s = sessions.deleteExpired(now);
        rateLimiter.purgeExpired(); // janelas de rate limit vencidas (tabela rate_limits)
        if (m + h + e + a + s > 0) {
            log.info("Retenção: {} métricas, {} horárias, {} eventos, {} acessos, {} sessões vencidas removidos",
                    m, h, e, a, s);
        }
    }
}
