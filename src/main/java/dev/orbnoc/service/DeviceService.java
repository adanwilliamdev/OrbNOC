package dev.orbnoc.service;

import dev.orbnoc.config.OrbNocProperties;
import dev.orbnoc.core.DiagnosticsService;
import dev.orbnoc.core.HostRejectedException;
import dev.orbnoc.core.SnmpCommunity;
import dev.orbnoc.core.NetGuard;
import dev.orbnoc.core.ServiceProbes;
import dev.orbnoc.domain.Device;
import dev.orbnoc.domain.MetricHourly;
import dev.orbnoc.repo.DeviceRepository;
import dev.orbnoc.repo.MetricHourlyRepository;
import dev.orbnoc.repo.MetricRepository;
import dev.orbnoc.web.api.ApiException;
import dev.orbnoc.web.api.Dto;
import dev.orbnoc.web.api.Validate;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DeviceService {

    private final DeviceRepository devices;
    private final MetricRepository metrics;
    private final MetricHourlyRepository hourly;
    private final OrbNocProperties props;
    private final TargetPolicy policy;
    private final SnmpCommunity communities;

    public DeviceService(
            DeviceRepository devices,
            MetricRepository metrics,
            MetricHourlyRepository hourly,
            OrbNocProperties props,
            TargetPolicy policy,
            SnmpCommunity communities) {
        this.communities = communities;
        this.devices = devices;
        this.metrics = metrics;
        this.hourly = hourly;
        this.props = props;
        this.policy = policy;
    }

    public List<Device> list(Long userId) {
        return devices.findByUserIdOrderByIdAsc(userId);
    }

    public Device get(Long userId, Long id) {
        return devices.findByIdAndUserId(id, userId).orElseThrow(() -> ApiException.notFound("Dispositivo não encontrado"));
    }

    /** Valida a sintaxe e o endereço-alvo conforme o papel do usuário; devolve o host normalizado. */
    public String checkTarget(Long userId, String host) {
        String parsed = NetGuard.parseHost(host);
        try {
            policy.resolveForUser(parsed, userId);
        } catch (HostRejectedException e) {
            throw ApiException.unprocessable(e.getMessage());
        }
        return parsed;
    }

    /** Tipos de checagem aceitos. icmp/tcp são sondas de rede; os demais, de serviço. */
    public static final java.util.Set<String> CHECK_TYPES = java.util.Set.of("icmp", "tcp", "http", "https", "ssl", "dns",
            "snmp");

    /**
     * Como {@link #checkTarget(Long, String)}, mas a checagem de DNS vigia um nome (não um endereço
     * alcançável), então só a sintaxe é validada e o nome não passa pela política de alvos.
     */
    public String checkTarget(Long userId, String host, String checkType) {
        if ("dns".equals(checkType)) return NetGuard.parseHost(host);
        return checkTarget(userId, host);
    }

    public Device create(Long userId, Dto.DeviceCreateIn in) {
        String name = Validate.text(in.name(), "Nome", 1, 255);
        if (devices.countByUserId(userId) >= props.maxDevicesPerUser()) {
            throw ApiException.unprocessable("Limite de " + props.maxDevicesPerUser() + " dispositivos por usuário atingido");
        }
        String checkType = in.checkType() == null ? "icmp" : in.checkType();
        Validate.require(CHECK_TYPES.contains(checkType), "Tipo de checagem inválido");
        String ip = checkTarget(userId, in.ip(), checkType);
        String location = Validate.optionalText(in.location(), "Local", 255);
        Integer port = in.port();
        if (port != null) Validate.range(port, "Porta", 1, 65535);
        int interval = in.intervalSeconds() == null ? 30 : Validate.range(in.intervalSeconds(), "Intervalo", props.minIntervalSeconds(), 3600);
        int threshold = in.failureThreshold() == null ? 3 : Validate.range(in.failureThreshold(), "Limite de falhas", 1, 20);
        Integer sla = in.slaThresholdMs();
        if (sla != null) Validate.range(sla, "Limite de latência", 1, 60000);

        Device d = new Device();
        d.setUserId(userId);
        d.setName(name);
        d.setIp(ip);
        d.setLocation(location);
        d.setCheckType(checkType);
        d.setPort(port);
        d.setIntervalSeconds(interval);
        d.setFailureThreshold(threshold);
        d.setSlaThresholdMs(sla);
        d.setHttpPath(in.httpPath());
        d.setExpectedStatus(in.expectedStatus());
        d.setKeyword(in.keyword());
        d.setDnsRecordType(in.dnsRecordType());
        d.setDnsExpected(in.dnsExpected());
        d.setCertWarnDays(in.certWarnDays());
        d.setGroupName(Validate.optionalText(in.groupName(), "Grupo", 100));
        normalize(d);
        if ("snmp".equals(d.getCheckType())) d.setKeyword(communities.seal(d.getKeyword()));
        try {
            return devices.saveAndFlush(d);
        } catch (DataIntegrityViolationException e) {
            throw ApiException.conflict("Já existe um dispositivo com este host");
        }
    }

    /** Atualização parcial: só campos presentes no corpo ({@code body}). */
    @Transactional
    public Device patch(Long userId, Long id, Map<String, Object> body) {
        Device d = get(userId, id);
        // "keyword" guarda a comunidade cifrada (snmp) ou a palavra-chave (http): nunca passa de um para o outro.
        String previousType = d.getCheckType();
        String sealedCommunity = "snmp".equals(previousType) ? d.getKeyword() : null;
        if (sealedCommunity != null) d.setKeyword(null);
        if (body.containsKey("name")) d.setName(Validate.text(str(body.get("name")), "Nome", 1, 255));
        if (body.containsKey("location")) d.setLocation(Validate.optionalText(str(body.get("location")), "Local", 255));
        if (body.containsKey("check_type")) {
            String type = str(body.get("check_type"));
            Validate.require(CHECK_TYPES.contains(type), "Tipo de checagem inválido");
            d.setCheckType(type);
        }
        if (body.containsKey("ip")) d.setIp(checkTarget(userId, str(body.get("ip")), d.getCheckType()));
        if (body.containsKey("http_path")) d.setHttpPath(str(body.get("http_path")));
        if (body.containsKey("expected_status")) d.setExpectedStatus(str(body.get("expected_status")));
        if (body.containsKey("keyword")) d.setKeyword(str(body.get("keyword")));
        if (body.containsKey("dns_record_type")) d.setDnsRecordType(str(body.get("dns_record_type")));
        if (body.containsKey("dns_expected")) d.setDnsExpected(str(body.get("dns_expected")));
        if (body.containsKey("cert_warn_days")) d.setCertWarnDays(integer(body.get("cert_warn_days")));
        if (body.containsKey("group_name")) d.setGroupName(Validate.optionalText(str(body.get("group_name")), "Grupo", 100));
        if (body.containsKey("port")) {
            Integer port = integer(body.get("port"));
            if (port != null) Validate.range(port, "Porta", 1, 65535);
            d.setPort(port);
        }
        if (body.containsKey("interval_seconds")) {
            d.setIntervalSeconds(Validate.range(integer(body.get("interval_seconds")), "Intervalo", props.minIntervalSeconds(), 3600));
        }
        if (body.containsKey("failure_threshold")) {
            d.setFailureThreshold(Validate.range(integer(body.get("failure_threshold")), "Limite de falhas", 1, 20));
        }
        if (body.containsKey("sla_threshold_ms")) {
            Integer sla = integer(body.get("sla_threshold_ms"));
            if (sla != null) Validate.range(sla, "Limite de latência", 1, 60000);
            d.setSlaThresholdMs(sla);
            if (sla == null) d.setSlaBreached(false);
        }
        if (body.containsKey("parent_id")) {
            Long parent = body.get("parent_id") == null ? null : longValue(body.get("parent_id"));
            if (parent != null) {
                get(userId, parent); // o pai precisa ser do mesmo usuário
                Validate.require(!devices.createsCycle(d.getId(), parent), "A dependência criaria um ciclo na topologia");
            }
            d.setParentId(parent);
        }
        if (body.containsKey("maintenance_until")) {
            d.setMaintenanceUntil(maintenance(body.get("maintenance_until")));
        }
        boolean wasSnmp = "snmp".equals(previousType);
        boolean isSnmp = "snmp".equals(d.getCheckType());
        if (wasSnmp != isSnmp && !body.containsKey("keyword")) d.setKeyword(null);
        normalize(d);
        if (isSnmp) {
            boolean keep = wasSnmp && str(body.get("keyword")) == null;
            d.setKeyword(keep && sealedCommunity != null ? sealedCommunity : communities.seal(d.getKeyword()));
        }
        try {
            devices.updateConfig(d);
            return devices.findById(d.getId()).orElse(d);
        } catch (DataIntegrityViolationException e) {
            throw ApiException.conflict("Já existe um dispositivo com este host");
        }
    }

    @Transactional
    public Device delete(Long userId, Long id) {
        Device d = get(userId, id);
        devices.lockForDelete(id);
        devices.delete(d); // métricas em cascata; eventos ficam sem vínculo (SET NULL)
        return d;
    }

    @Transactional
    public Device configureSla(Long userId, Long id, Integer thresholdMs) {
        Device d = get(userId, id);
        if (thresholdMs != null) Validate.range(thresholdMs, "Limite de latência", 1, 60000);
        d.setSlaThresholdMs(thresholdMs);
        devices.updateConfig(d);
        return devices.findById(d.getId()).orElse(d);
    }

    /** Histórico: até 24 h usa amostras brutas; acima disso, agregados por hora. */
    public Map<String, Object> history(Long userId, Long id, int hours) {
        get(userId, id);
        Validate.require(hours >= 1 && hours <= 720, "Período: de 1 a 720 horas");
        Instant since = Instant.now().minus(Duration.ofHours(hours));
        if (hours <= 24) {
            List<Dto.MetricOut> points = metrics
                    .findByDeviceIdAndRecordedAtGreaterThanEqualOrderByRecordedAtAsc(id, since, 5000)
                    .stream()
                    .map(Dto.MetricOut::from)
                    .toList();
            return Map.of("granularity", "raw", "points", points);
        }
        List<Map<String, Object>> points = hourly.findByDeviceIdAndHourStartGreaterThanEqualOrderByHourStartAsc(id, since).stream()
                .map(DeviceService::hourlyPoint)
                .toList();
        return Map.of("granularity", "hourly", "points", points);
    }

    @Transactional
    public void setPaused(Long userId, Long id, boolean paused) {
        get(userId, id);
        devices.setPaused(id, paused);
    }

    /** Uma amostra bruta ({@code total = 1}) ou o agregado de uma hora. */
    public record Sample(Instant at, long total, long ok, Double latency) {}

    /** Mesma regra de {@link #history}: até 24 h, amostras brutas; acima disso, agregados por hora. */
    public List<Sample> samples(Long userId, Long id, int hours) {
        get(userId, id);
        Instant since = Instant.now().minus(Duration.ofHours(hours));
        if (hours <= 24) {
            return metrics.findByDeviceIdAndRecordedAtGreaterThanEqualOrderByRecordedAtAsc(id, since, 20000).stream()
                    .map(m -> new Sample(m.getRecordedAt(), 1, m.isOk() ? 1 : 0, m.getLatency()))
                    .toList();
        }
        return hourly.findByDeviceIdAndHourStartGreaterThanEqualOrderByHourStartAsc(id, since).stream()
                .map(h -> new Sample(h.getHourStart(), h.getSamples(), h.getOkSamples(), h.getAvgLatency()))
                .toList();
    }

    private static Map<String, Object> hourlyPoint(MetricHourly h) {
        Map<String, Object> p = new java.util.LinkedHashMap<>();
        p.put("hour", h.getHourStart());
        p.put("samples", h.getSamples());
        p.put("ok_samples", h.getOkSamples());
        p.put("avg_latency", h.getAvgLatency());
        p.put("min_latency", h.getMinLatency());
        p.put("max_latency", h.getMaxLatency());
        return p;
    }

    /**
     * Valida os campos específicos do tipo de checagem e zera os que não se aplicam, para o banco
     * nunca guardar (nem a unicidade considerar) configuração de outro tipo.
     */
    static void normalize(Device d) {
        String type = d.getCheckType();
        boolean web = "http".equals(type) || "https".equals(type);
        boolean tls = "https".equals(type) || "ssl".equals(type);
        if (d.getPort() != null) Validate.range(d.getPort(), "Porta", 1, 65535);
        switch (type) {
            case "tcp" -> Validate.require(d.getPort() != null, "Informe a porta para checagem TCP");
            case "http", "https", "ssl", "snmp" -> { /* porta opcional: 80 / 443 por padrão */ }
            default -> d.setPort(null);
        }

        if (web) {
            String path = d.getHttpPath() == null || d.getHttpPath().isBlank() ? "/" : d.getHttpPath().strip();
            Validate.require(ServiceProbes.validPath(path), "Caminho: comece com / e use só caracteres de URL (até 512)");
            d.setHttpPath(path);
            String status = d.getExpectedStatus() == null || d.getExpectedStatus().isBlank() ? null : d.getExpectedStatus().strip();
            Validate.require(status == null || ServiceProbes.validStatusSpec(status),
                    "Status esperado: use 200, 200-299 ou uma lista como 200-299,301");
            d.setExpectedStatus(status);
            String keyword = Validate.optionalText(d.getKeyword(), "Palavra-chave", 255);
            Validate.require(keyword == null || keyword.chars().noneMatch(Character::isISOControl),
                    "Palavra-chave: sem caracteres de controle");
            d.setKeyword(keyword);
        } else if ("snmp".equals(type)) {
            String community = Validate.optionalText(d.getKeyword(), "Comunidade SNMP", 255);
            d.setKeyword(community == null ? "public" : community);
            d.setHttpPath(null);
            d.setExpectedStatus(null);
        } else {
            d.setHttpPath(null);
            d.setExpectedStatus(null);
            d.setKeyword(null);
        }

        if (tls) {
            Integer warn = d.getCertWarnDays();
            if (warn == null && "ssl".equals(type)) warn = 14; // a checagem de certificado existe para avisar
            if (warn != null) Validate.range(warn, "Aviso de certificado (dias)", 1, 365);
            d.setCertWarnDays(warn);
        } else {
            d.setCertWarnDays(null);
            d.setCertDaysLeft(null);
            d.setCertAlerted(false);
        }

        if ("dns".equals(type)) {
            String record = d.getDnsRecordType() == null || d.getDnsRecordType().isBlank()
                    ? "A"
                    : d.getDnsRecordType().strip().toUpperCase(java.util.Locale.ROOT);
            Validate.require(DiagnosticsService.RECORD_TYPES.contains(record), "Tipo de registro DNS não suportado");
            d.setDnsRecordType(record);
            d.setDnsExpected(Validate.optionalText(d.getDnsExpected(), "Valor esperado", 255));
        } else {
            d.setDnsRecordType(null);
            d.setDnsExpected(null);
        }
    }

    /** {@code null} encerra a manutenção; senão um instante ISO-8601 no futuro, de até 30 dias. */
    private static Instant maintenance(Object value) {
        if (value == null) return null;
        Instant until;
        try {
            until = Instant.parse(String.valueOf(value));
        } catch (java.time.format.DateTimeParseException e) {
            throw ApiException.unprocessable("Manutenção: use data/hora ISO-8601, ex.: 2026-12-01T03:00:00Z");
        }
        Instant now = Instant.now();
        Validate.require(until.isAfter(now), "Manutenção: o fim deve estar no futuro");
        Validate.require(until.isBefore(now.plus(Duration.ofDays(30))), "Manutenção: no máximo 30 dias");
        return until;
    }

    private static Long longValue(Object value) {
        if (value instanceof Number n) return n.longValue();
        try {
            return Long.parseLong(String.valueOf(value));
        } catch (NumberFormatException e) {
            throw ApiException.unprocessable("Valor numérico inválido");
        }
    }

    private static String str(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static Integer integer(Object value) {
        if (value == null) return null;
        if (value instanceof Number n) return n.intValue();
        try {
            return Integer.parseInt(String.valueOf(value));
        } catch (NumberFormatException e) {
            throw ApiException.unprocessable("Valor numérico inválido");
        }
    }
}
