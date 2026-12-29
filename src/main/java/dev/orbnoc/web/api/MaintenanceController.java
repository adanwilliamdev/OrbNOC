package dev.orbnoc.web.api;

import dev.orbnoc.domain.User;
import dev.orbnoc.service.AuthService;
import dev.orbnoc.service.MaintenanceService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/maintenance")
public class MaintenanceController {

    private final AuthService auth;
    private final MaintenanceService maintenance;

    public MaintenanceController(AuthService auth, MaintenanceService maintenance) {
        this.auth = auth;
        this.maintenance = maintenance;
    }

    @GetMapping
    List<Dto.MaintenanceOut> list(HttpServletRequest request) {
        return maintenance.list(auth.requireUser(request).getId());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Dto.MaintenanceOut create(@RequestBody Dto.MaintenanceIn body, HttpServletRequest request) {
        User user = auth.requireUser(request);
        return maintenance.create(user.getId(), body);
    }

    @DeleteMapping("/{id}")
    Map<String, Object> delete(@PathVariable Long id, HttpServletRequest request) {
        maintenance.delete(auth.requireUser(request).getId(), id);
        return Map.of("success", true);
    }
}
