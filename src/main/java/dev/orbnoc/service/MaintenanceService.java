package dev.orbnoc.service;

import dev.orbnoc.core.MaintenanceSchedule;
import dev.orbnoc.domain.Device;
import dev.orbnoc.repo.MaintenanceRepository;
import dev.orbnoc.web.api.ApiException;
import dev.orbnoc.web.api.Dto;
import dev.orbnoc.web.api.Validate;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/** Cadastro das janelas de manutenção recorrentes e a pergunta "este dispositivo está em manutenção?". */
@Service
public class MaintenanceService {

    static final int MAX_WINDOWS = 100;

    /** Uma janela com seu alvo: um dispositivo ou um grupo. */
    public record Rule(Long deviceId, String groupName, MaintenanceSchedule.Window window) {
        boolean appliesTo(Device d) {
            return deviceId != null ? deviceId.equals(d.getId()) : groupName.equals(d.getGroupName());
        }
    }

    private final MaintenanceRepository repository;
    private final DeviceService devices;

    public MaintenanceService(MaintenanceRepository repository, DeviceService devices) {
        this.repository = repository;
        this.devices = devices;
    }

    public List<Dto.MaintenanceOut> list(Long userId) {
        return repository.findByUser(userId).stream().map(MaintenanceService::view).toList();
    }

    public Dto.MaintenanceOut create(Long userId, Dto.MaintenanceIn in) {
        Validate.require(repository.count(userId) < MAX_WINDOWS, "Limite de " + MAX_WINDOWS + " janelas atingido");
        String group = Validate.optionalText(in.groupName(), "Grupo", 100);
        Validate.require((in.deviceId() == null) != (group == null), "Escolha um dispositivo ou um grupo");
        if (in.deviceId() != null) devices.get(userId, in.deviceId()); // precisa ser do próprio usuário
        Validate.require(in.days() != null && !in.days().isEmpty(), "Marque pelo menos um dia da semana");
        TreeSet<Integer> days = new TreeSet<>();
        for (Integer day : in.days()) days.add(Validate.range(day, "Dia da semana", 1, 7));
        int minutes = Validate.range(in.durationMinutes(), "Duração (minutos)", 1, 1440);
        LocalTime start;
        try {
            start = LocalTime.parse(String.valueOf(in.start())).withSecond(0).withNano(0);
        } catch (DateTimeParseException e) {
            throw ApiException.unprocessable("Hora de início: use HH:mm");
        }
        String zone = in.timezone() == null ? "" : in.timezone().strip();
        Validate.require(ZoneId.getAvailableZoneIds().contains(zone), "Fuso horário desconhecido (ex.: America/Sao_Paulo)");
        String csv = days.stream().map(String::valueOf).collect(Collectors.joining(","));
        MaintenanceRepository.Row row =
                new MaintenanceRepository.Row(0, in.deviceId(), group, csv, start, minutes, zone);
        long id = repository.insert(userId, row);
        return view(new MaintenanceRepository.Row(id, in.deviceId(), group, csv, start, minutes, zone));
    }

    public void delete(Long userId, long id) {
        if (!repository.delete(userId, id)) throw ApiException.notFound("Janela não encontrada");
    }

    public List<Rule> rules(Long userId) {
        return repository.findByUser(userId).stream()
                .map(r -> new Rule(r.deviceId(), r.groupName(), new MaintenanceSchedule.Window(
                        days(r.days()), r.start(), Duration.ofMinutes(r.durationMinutes()), ZoneId.of(r.timezone()))))
                .toList();
    }

    /** {@code maintenance_until} do dispositivo somado às regras que o alcançam. */
    public static boolean inMaintenance(Device device, List<Rule> rules, Instant at) {
        List<MaintenanceSchedule.Window> windows =
                rules.stream().filter(r -> r.appliesTo(device)).map(Rule::window).toList();
        return MaintenanceSchedule.inMaintenance(device.getMaintenanceUntil(), windows, at);
    }

    private static Set<DayOfWeek> days(String csv) {
        return Arrays.stream(csv.split(",")).map(s -> DayOfWeek.of(Integer.parseInt(s))).collect(Collectors.toSet());
    }

    private static Dto.MaintenanceOut view(MaintenanceRepository.Row r) {
        return new Dto.MaintenanceOut(
                r.id(), r.deviceId(), r.groupName(),
                Arrays.stream(r.days().split(",")).map(Integer::valueOf).toList(),
                r.start().toString(), r.durationMinutes(), r.timezone());
    }
}
