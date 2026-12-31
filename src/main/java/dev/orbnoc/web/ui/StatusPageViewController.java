package dev.orbnoc.web.ui;

import dev.orbnoc.domain.Device;
import dev.orbnoc.domain.User;
import dev.orbnoc.repo.DeviceRepository;
import dev.orbnoc.repo.StatusPageRepository;
import dev.orbnoc.service.AuthService;
import dev.orbnoc.service.DeviceService;
import dev.orbnoc.service.EventService;
import dev.orbnoc.service.MaintenanceService;
import dev.orbnoc.service.SlaService;
import dev.orbnoc.web.api.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

/** Gestão das páginas de status e a página pública, que nunca mostra hosts nem erros. */
@Controller
public class StatusPageViewController {

    public record Service(String name, String state, String css, Double uptime) {}

    private final AuthService auth;
    private final DeviceService devices;
    private final DeviceRepository deviceRepository;
    private final EventService events;
    private final SlaService sla;
    private final MaintenanceService maintenance;
    private final StatusPageRepository pages;

    public StatusPageViewController(
            AuthService auth,
            DeviceService devices,
            DeviceRepository deviceRepository,
            EventService events,
            SlaService sla,
            MaintenanceService maintenance,
            StatusPageRepository pages) {
        this.auth = auth;
        this.devices = devices;
        this.deviceRepository = deviceRepository;
        this.events = events;
        this.sla = sla;
        this.maintenance = maintenance;
        this.pages = pages;
    }

    @GetMapping("/status-pages")
    String manage(HttpServletRequest request, Model model) {
        User user = auth.currentUserOrNull(request);
        if (user == null) return "redirect:/login";
        model.addAttribute("user", user);
        model.addAttribute("isAdmin", "admin".equals(user.getRole()));
        model.addAttribute("nav", "status-pages");
        model.addAttribute("unread", events.unreadCount(user.getId()));
        model.addAttribute("groups", devices.list(user.getId()).stream()
                .map(Device::getGroupName).filter(Objects::nonNull).distinct().sorted().toList());
        model.addAttribute("pages", pages.findByUser(user.getId()));
        return "status-pages";
    }

    @GetMapping("/status/{slug}")
    String status(@PathVariable String slug, Model model) {
        StatusPageRepository.Page page = pages.findBySlug(slug)
                .orElseThrow(() -> ApiException.notFound("Página não encontrada"));
        List<Device> list = devices.list(page.userId()).stream()
                .filter(d -> page.groupName().equals(d.getGroupName()))
                .sorted(Comparator.comparing(Device::getName, String.CASE_INSENSITIVE_ORDER))
                .toList();
        Set<Long> paused = deviceRepository.pausedIds(page.userId());
        List<MaintenanceService.Rule> rules = maintenance.rules(page.userId());
        Map<Long, SlaService.SlaWindow> month = sla.byDevice(list.stream().map(Device::getId).toList(), "30d");
        Instant now = Instant.now();
        List<Service> services = list.stream().map(d -> {
            SlaService.SlaWindow w = month.get(d.getId());
            Double uptime = w == null ? null : w.uptimePct();
            if (paused.contains(d.getId())) return new Service(d.getName(), "Sem monitoramento", "idle", uptime);
            if (MaintenanceService.inMaintenance(d, rules, now)) {
                return new Service(d.getName(), "Em manutenção", "info", uptime);
            }
            return switch (d.getStatus()) {
                case "online" -> new Service(d.getName(), "Operacional", "ok", uptime);
                case "offline" -> new Service(d.getName(), "Fora do ar", "bad", uptime);
                default -> new Service(d.getName(), "Aguardando", "idle", uptime);
            };
        }).toList();
        model.addAttribute("title", page.groupName());
        model.addAttribute("services", services);
        model.addAttribute("down", services.stream().filter(s -> s.css().equals("bad")).count());
        model.addAttribute("outages", pages.outages(page.userId(), page.groupName(), now.minus(Duration.ofDays(7))));
        return "status";
    }
}
