package dev.orbnoc.web.api;

import dev.orbnoc.domain.User;
import dev.orbnoc.service.AuthService;
import dev.orbnoc.service.DeviceCsvService;
import dev.orbnoc.service.RealtimeHub;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class DeviceCsvController {

    public record CsvIn(String csv) {}

    private final AuthService auth;
    private final DeviceCsvService csv;
    private final RealtimeHub hub;

    public DeviceCsvController(AuthService auth, DeviceCsvService csv, RealtimeHub hub) {
        this.auth = auth;
        this.csv = csv;
        this.hub = hub;
    }

    @GetMapping("/api/devices/export.csv")
    ResponseEntity<byte[]> export(HttpServletRequest request) {
        User user = auth.requireUser(request);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_TYPE, "text/csv; charset=UTF-8")
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"monitores.csv\"")
                .body(csv.export(user.getId()).getBytes(StandardCharsets.UTF_8));
    }

    @PostMapping("/api/devices/import")
    DeviceCsvService.ImportResult importCsv(@RequestBody CsvIn body, HttpServletRequest request) {
        User user = auth.requireUser(request);
        DeviceCsvService.ImportResult result = csv.importCsv(user.getId(), body.csv());
        hub.publishDevices(user.getId());
        return result;
    }
}
