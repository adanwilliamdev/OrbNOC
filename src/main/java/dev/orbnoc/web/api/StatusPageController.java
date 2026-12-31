package dev.orbnoc.web.api;

import dev.orbnoc.domain.User;
import dev.orbnoc.repo.StatusPageRepository;
import dev.orbnoc.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Map;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class StatusPageController {

    public record StatusPageIn(String groupName) {}

    private static final SecureRandom RANDOM = new SecureRandom();

    private final AuthService auth;
    private final StatusPageRepository pages;

    public StatusPageController(AuthService auth, StatusPageRepository pages) {
        this.auth = auth;
        this.pages = pages;
    }

    @PostMapping("/api/status-pages")
    Map<String, Object> create(@RequestBody StatusPageIn body, HttpServletRequest request) {
        User user = auth.requireUser(request);
        String group = Validate.text(body.groupName(), "Grupo", 1, 100);
        byte[] bytes = new byte[16]; // endereço impossível de adivinhar
        RANDOM.nextBytes(bytes);
        pages.create(user.getId(), group, HexFormat.of().formatHex(bytes));
        return Map.of("success", true);
    }

    @DeleteMapping("/api/status-pages/{id}")
    Map<String, Object> delete(@PathVariable long id, HttpServletRequest request) {
        User user = auth.requireUser(request);
        pages.delete(user.getId(), id);
        return Map.of("success", true);
    }
}
