package dev.orbnoc.web.api;

import dev.orbnoc.domain.User;
import dev.orbnoc.service.AuthService;
import dev.orbnoc.service.DeviceService;
import dev.orbnoc.service.RealtimeHub;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class PauseController {

    public record PauseIn(boolean paused) {}

    private final AuthService auth;
    private final DeviceService devices;
    private final RealtimeHub hub;

    public PauseController(AuthService auth, DeviceService devices, RealtimeHub hub) {
        this.auth = auth;
        this.devices = devices;
        this.hub = hub;
    }

    @PostMapping("/api/devices/{id}/pause")
    Map<String, Object> pause(@PathVariable Long id, @RequestBody PauseIn body, HttpServletRequest request) {
        User user = auth.requireUser(request);
        devices.setPaused(user.getId(), id, body.paused());
        hub.publishDevices(user.getId());
        return Map.of("paused", body.paused());
    }
}
