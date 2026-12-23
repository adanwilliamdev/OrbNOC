package dev.orbnoc.web.api;

import dev.orbnoc.config.OrbNocProperties;
import dev.orbnoc.core.HostRejectedException;
import dev.orbnoc.core.ProbeResult;
import dev.orbnoc.core.Prober;
import dev.orbnoc.core.RateLimiter;
import dev.orbnoc.domain.Device;
import dev.orbnoc.domain.Event;
import dev.orbnoc.domain.User;
import dev.orbnoc.repo.DeviceRepository;
import dev.orbnoc.service.AuthService;
import dev.orbnoc.service.CheckService;
import dev.orbnoc.service.DeviceService;
import dev.orbnoc.service.NotificationDispatcher;
import dev.orbnoc.service.ProbeRunner;
import dev.orbnoc.service.RealtimeHub;
import dev.orbnoc.service.TargetPolicy;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/devices")
public class DeviceController {

    /** Ping manual e teste de porta por usuário; folgado para o botão "testar todos". */
    static final int MANUAL_CHECKS_PER_MINUTE = 120;

    private final AuthService auth;
    private final DeviceService service;
    private final DeviceRepository devices;
    private final CheckService checks;
    private final RealtimeHub hub;
    private final NotificationDispatcher dispatcher;
    private final OrbNocProperties props;
    private final TargetPolicy policy;
    private final ProbeRunner runner;
    private final TransactionTemplate tx;
    private final RateLimiter limiter;

    public DeviceController(
            AuthService auth,
            DeviceService service,
            DeviceRepository devices,
            CheckService checks,
            RealtimeHub hub,
            NotificationDispatcher dispatcher,
            OrbNocProperties props,
            TargetPolicy policy,
            ProbeRunner runner,
            TransactionTemplate tx,
            RateLimiter limiter) {
        this.auth = auth;
        this.service = service;
        this.devices = devices;
        this.checks = checks;
        this.hub = hub;
        this.dispatcher = dispatcher;
        this.props = props;
        this.policy = policy;
        this.runner = runner;
        this.tx = tx;
        this.limiter = limiter;
    }

    private void throttle(Long userId) {
        if (limiter.hit("manual-check:" + userId, 60) > MANUAL_CHECKS_PER_MINUTE) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Muitas checagens manuais; aguarde um minuto");
        }
    }

    @GetMapping
    List<Dto.DeviceOut> list(HttpServletRequest request) {
        User user = auth.requireUser(request);
        return service.list(user.getId()).stream().map(Dto.DeviceOut::from).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Dto.DeviceOut create(@RequestBody Dto.DeviceCreateIn body, HttpServletRequest request) {
        User user = auth.requireUser(request);
        Device created = service.create(user.getId(), body);
        hub.publishDevices(user.getId());
        return Dto.DeviceOut.from(created);
    }

    @GetMapping("/{id}")
    Dto.DeviceOut get(@PathVariable Long id, HttpServletRequest request) {
        User user = auth.requireUser(request);
        return Dto.DeviceOut.from(service.get(user.getId(), id));
    }

    @PatchMapping("/{id}")
    Dto.DeviceOut patch(@PathVariable Long id, @RequestBody Map<String, Object> body, HttpServletRequest request) {
        User user = auth.requireUser(request);
        Device updated = service.patch(user.getId(), id, body);
        hub.publishDevices(user.getId());
        return Dto.DeviceOut.from(updated);
    }

    @DeleteMapping("/{id}")
    Map<String, Object> delete(@PathVariable Long id, HttpServletRequest request) {
        User user = auth.requireUser(request);
        service.delete(user.getId(), id);
        hub.publishDevices(user.getId());
        return Map.of("success", true);
    }

    @GetMapping("/{id}/history")
    Map<String, Object> history(
            @PathVariable Long id, @RequestParam(defaultValue = "24") int hours, HttpServletRequest request) {
        User user = auth.requireUser(request);
        return service.history(user.getId(), id, hours);
    }

    /** Checagem manual imediata; atualiza estado, métrica e eventos como o monitor. */
    @PostMapping("/{id}/ping")
    Dto.DevicePingOut ping(@PathVariable Long id, HttpServletRequest request) {
        User user = auth.requireUser(request);
        Device snapshot = service.get(user.getId(), id);
        throttle(user.getId());
        ProbeResult finalResult = runner.run(ProbeRunner.Target.of(snapshot), "admin".equals(user.getRole()));
        Instant now = Instant.now();
        List<Event> created = new ArrayList<>();
        Device[] updated = new Device[1];
        tx.executeWithoutResult(status -> {
            // trava a linha: o dono já foi conferido acima e não muda
            Device d = devices.lockByIdInOrderByIdAsc(List.of(id)).stream()
                    .findFirst()
                    .orElseThrow(() -> ApiException.notFound("Dispositivo não encontrado"));
            created.addAll(checks.apply(d, finalResult, now));
            updated[0] = d;
        });
        Device d = updated[0];
        hub.publishDevices(user.getId());
        for (Event event : created) hub.publishEvent(event);
        if (!created.isEmpty()) dispatcher.dispatchAsync(); // os eventos já estão na fila de notificações
        return new Dto.DevicePingOut(
                d.getId(), d.getName(), d.getIp(), d.getStatus(), finalResult.ok() ? finalResult.latencyMs() : null,
                finalResult.method(), finalResult.ok() ? null : finalResult.error(), now);
    }

    @PostMapping("/{id}/check-port")
    Map<String, Object> checkPort(@PathVariable Long id, @RequestBody Dto.PortCheckIn body, HttpServletRequest request) {
        User user = auth.requireUser(request);
        Device d = service.get(user.getId(), id);
        int port = Validate.range(body.port(), "Porta", 1, 65535);
        throttle(user.getId());
        String address;
        try {
            address = policy.resolveForUser(d.getIp(), user.getId()).get(0);
        } catch (HostRejectedException e) {
            throw ApiException.unprocessable(e.getMessage());
        }
        ProbeResult r = Prober.tcpProbe(address, port, props.probeTimeoutSeconds(), false);
        return Map.of("port", port, "open", r.ok(), "latency_ms", r.ok() ? r.latencyMs() : 0.0);
    }
}
