package dev.orbnoc.service;

import dev.orbnoc.core.Csv;
import dev.orbnoc.core.HostRejectedException;
import dev.orbnoc.domain.Device;
import dev.orbnoc.web.api.ApiException;
import dev.orbnoc.web.api.Dto;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.HashMap;
import org.springframework.stereotype.Service;

/** Exportação e cadastro em lote de monitores. A comunidade SNMP nunca é exportada. */
@Service
public class DeviceCsvService {

    static final int MAX_ROWS = 500;

    private static final List<String> COLUMNS = List.of(
            "name", "ip", "location", "check_type", "port", "interval_seconds", "failure_threshold",
            "sla_threshold_ms", "group_name", "http_path", "expected_status", "keyword", "dns_record_type",
            "dns_expected", "cert_warn_days");

    public record ImportResult(int created, List<String> errors) {}

    private final DeviceService devices;

    public DeviceCsvService(DeviceService devices) {
        this.devices = devices;
    }

    public String export(Long userId) {
        StringBuilder out = new StringBuilder("\uFEFF").append(Csv.line(COLUMNS)).append("\r\n");
        for (Device d : devices.list(userId)) {
            out.append(Csv.line(java.util.Arrays.asList(
                            d.getName(), d.getIp(), d.getLocation(), d.getCheckType(), text(d.getPort()),
                            text(d.getIntervalSeconds()), text(d.getFailureThreshold()), text(d.getSlaThresholdMs()),
                            d.getGroupName(), d.getHttpPath(), d.getExpectedStatus(),
                            "snmp".equals(d.getCheckType()) ? null : d.getKeyword(),
                            d.getDnsRecordType(), d.getDnsExpected(), text(d.getCertWarnDays()))))
                    .append("\r\n");
        }
        return out.toString();
    }

    /** Cada linha é independente: as válidas entram mesmo que outras falhem. */
    public ImportResult importCsv(Long userId, String csv) {
        if (csv == null || csv.isBlank()) throw ApiException.unprocessable("Arquivo vazio");
        List<List<String>> rows = Csv.parse(csv);
        List<String> header = rows.get(0).stream().map(h -> h.toLowerCase(Locale.ROOT)).toList();
        if (!header.contains("name") || !header.contains("ip")) {
            throw ApiException.unprocessable("O cabeçalho precisa ter as colunas name e ip");
        }
        if (rows.size() - 1 > MAX_ROWS) throw ApiException.unprocessable("Máximo de " + MAX_ROWS + " linhas");
        int created = 0;
        List<String> errors = new ArrayList<>();
        for (int i = 1; i < rows.size(); i++) {
            Map<String, String> v = new HashMap<>();
            for (int c = 0; c < Math.min(header.size(), rows.get(i).size()); c++) {
                if (!rows.get(i).get(c).isBlank()) v.put(header.get(c), rows.get(i).get(c));
            }
            try {
                devices.create(userId, new Dto.DeviceCreateIn(
                        v.get("name"), v.get("ip"), v.get("location"), v.getOrDefault("check_type", "icmp"),
                        number(v, "port"), number(v, "interval_seconds"), number(v, "failure_threshold"),
                        number(v, "sla_threshold_ms"), v.get("http_path"), v.get("expected_status"),
                        v.get("keyword"), v.get("dns_record_type"), v.get("dns_expected"),
                        number(v, "cert_warn_days"), v.get("group_name")));
                created++;
            } catch (ApiException | HostRejectedException e) {
                errors.add("Linha " + (i + 1) + ": " + e.getMessage());
            }
        }
        return new ImportResult(created, errors);
    }

    private static Integer number(Map<String, String> v, String key) {
        try {
            return v.containsKey(key) ? Integer.valueOf(v.get(key)) : null;
        } catch (NumberFormatException e) {
            throw ApiException.unprocessable(key + " precisa ser um número");
        }
    }

    private static String text(Object value) {
        return value == null ? null : value.toString();
    }
}
