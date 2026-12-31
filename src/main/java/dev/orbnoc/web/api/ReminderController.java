package dev.orbnoc.web.api;

import dev.orbnoc.domain.User;
import dev.orbnoc.repo.ReminderRepository;
import dev.orbnoc.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ReminderController {

    /** {@code afterMinutes} nulo desliga o lembrete. */
    public record ReminderIn(Integer afterMinutes, String channel) {}

    private final AuthService auth;
    private final ReminderRepository reminders;

    public ReminderController(AuthService auth, ReminderRepository reminders) {
        this.auth = auth;
        this.reminders = reminders;
    }

    @GetMapping("/api/alerts/reminder")
    Map<String, Object> get(HttpServletRequest request) {
        User user = auth.requireUser(request);
        Map<String, Object> out = new HashMap<>();
        reminders.find(user.getId()).ifPresent(s -> {
            out.put("after_minutes", s.afterMinutes());
            out.put("channel", s.channel());
        });
        return out;
    }

    @PutMapping("/api/alerts/reminder")
    Map<String, Object> put(@RequestBody ReminderIn body, HttpServletRequest request) {
        User user = auth.requireUser(request);
        if (body.afterMinutes() == null) {
            reminders.delete(user.getId());
        } else {
            int minutes = Validate.range(body.afterMinutes(), "Minutos", 5, 1440);
            Validate.require(
                    body.channel() != null && Set.of("telegram", "webhook", "email").contains(body.channel()),
                    "Canal inválido");
            reminders.save(user.getId(), new ReminderRepository.Setting(minutes, body.channel()));
        }
        return Map.of("success", true);
    }
}
