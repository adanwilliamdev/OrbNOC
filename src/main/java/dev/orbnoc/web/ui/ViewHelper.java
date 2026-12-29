package dev.orbnoc.web.ui;

import dev.orbnoc.web.api.Dto;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import org.springframework.stereotype.Component;

/** Funções de apresentação usadas nos templates como {@code ${@fmt.metodo(...)}}. */
@Component("fmt")
public class ViewHelper {

    private static final Locale PT = Locale.forLanguageTag("pt-BR");
    private static final DateTimeFormatter UTC_TEXT = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(ZoneOffset.UTC);

    public String ms(Double v) {
        if (v == null) return "—";
        return v >= 100 ? String.format(PT, "%.0f ms", v) : String.format(PT, "%.1f ms", v);
    }

    public String num(Double v, int decimals) {
        return v == null ? "—" : String.format(PT, "%." + decimals + "f", v);
    }

    public String pct(Double v, int decimals) {
        return v == null ? "—" : String.format(PT, "%." + decimals + "f%%", v);
    }

    public String latencyClass(Double v) {
        if (v == null) return "idle";
        return v < 50 ? "ok" : v < 150 ? "warn" : "bad";
    }

    public String statusLabel(String s) {
        return switch (s == null ? "" : s) {
            case "online" -> "Online";
            case "offline" -> "Offline";
            default -> "Aguardando";
        };
    }

    public String statusClass(String s) {
        return switch (s == null ? "" : s) {
            case "online" -> "ok";
            case "offline" -> "bad";
            default -> "idle";
        };
    }

    public String roleLabel(String role) {
        return "admin".equals(role) ? "Administrador" : "Usuário";
    }

    public String ago(Instant t) {
        if (t == null) return "nunca";
        long s = Math.max(0, Duration.between(t, Instant.now()).getSeconds());
        if (s < 5) return "agora";
        if (s < 60) return "há " + s + " s";
        if (s < 3600) return "há " + s / 60 + " min";
        if (s < 86400) return "há " + s / 3600 + " h";
        return "há " + s / 86400 + " d";
    }

    /** Há quanto tempo o estado atual dura, como "3h 12min". */
    public String since(Instant t) {
        if (t == null) return "—";
        long m = Math.max(0, Duration.between(t, Instant.now()).toMinutes());
        if (m < 1) return "menos de 1 min";
        if (m < 60) return m + " min";
        if (m < 1440) return m / 60 + "h " + m % 60 + "min";
        return m / 1440 + "d " + (m % 1440) / 60 + "h";
    }

    public String iso(Instant t) {
        return t == null ? "" : t.toString();
    }

    /** Texto provisório em UTC; o navegador troca pelo horário local (data-localtime). */
    public String utc(Instant t) {
        return t == null ? "—" : UTC_TEXT.format(t);
    }

    public String kindLabel(String kind) {
        return switch (kind == null ? "" : kind) {
            case "offline" -> "Host offline";
            case "recovered" -> "Host recuperado";
            case "sla_breach" -> "Latência acima do limite";
            case "sla_recovered" -> "Latência normalizada";
            case "cert_expiring" -> "Certificado perto de vencer";
            case "cert_renewed" -> "Certificado renovado";
            default -> "Aviso";
        };
    }

    /** Descrição curta da checagem do monitor, para o detalhe da linha. */
    public String checkLabel(Dto.DeviceOut d) {
        String path = d.httpPath() == null ? "/" : d.httpPath();
        return switch (d.checkType() == null ? "" : d.checkType()) {
            case "tcp" -> "TCP porta " + d.port();
            case "http" -> "HTTP " + path + (d.port() != null ? " (porta " + d.port() + ")" : "");
            case "https" -> "HTTPS " + path + (d.port() != null ? " (porta " + d.port() + ")" : "");
            case "ssl" -> "Certificado SSL" + (d.port() != null ? " (porta " + d.port() + ")" : "");
            case "snmp" -> "SNMP" + (d.port() != null ? " (porta " + d.port() + ")" : "");
            case "dns" -> "DNS " + (d.dnsRecordType() == null ? "A" : d.dnsRecordType());
            default -> "ICMP (ping)";
        };
    }

    /** Rótulo curto do tipo (ICMP, TCP, HTTP...). */
    public String typeBadge(String checkType) {
        return checkType == null ? "ICMP" : checkType.toUpperCase(Locale.ROOT);
    }

    /** Dias até o certificado vencer, em texto. */
    public String certDays(Integer days) {
        if (days == null) return "—";
        if (days < 0) return "expirado há " + (-days) + (days == -1 ? " dia" : " dias");
        return days + (days == 1 ? " dia" : " dias");
    }

    /** Classe de cor do certificado: ruim com 7 dias ou menos, aviso até o limite configurado. */
    public String certClass(Integer days, Integer warnDays) {
        if (days == null) return "";
        if (days <= 7) return "text-bad";
        return warnDays != null && days <= warnDays ? "text-warn" : "";
    }

    public String severityClass(String sev) {
        return switch (sev == null ? "" : sev) {
            case "error" -> "bad";
            case "warning" -> "warn";
            case "success" -> "ok";
            default -> "info";
        };
    }

    public String severityLabel(String sev) {
        return switch (sev == null ? "" : sev) {
            case "error" -> "Crítico";
            case "warning" -> "Aviso";
            case "success" -> "Resolvido";
            default -> "Info";
        };
    }

    public String barClass(Double v) {
        return latencyClass(v);
    }

    // ---- links que preservam filtros e ordenação ----------------------------------------------------

    public String filterUrl(DeviceQuery.Params p, String status) {
        return buildUrl(p.q(), status, p.min(), p.max(), p.sort(), p.dir(), p.grupo());
    }

    public String sortUrl(DeviceQuery.Params p, String field) {
        String dir = field.equals(p.sort()) && "asc".equals(p.dir()) ? "desc" : "asc";
        return buildUrl(p.q(), p.status(), p.min(), p.max(), field, dir, p.grupo());
    }

    public String sortMark(DeviceQuery.Params p, String field) {
        if (!field.equals(p.sort())) return "";
        return "asc".equals(p.dir()) ? "▲" : "▼";
    }

    static String buildUrl(String q, String status, String min, String max, String sort, String dir) {
        return buildUrl(q, status, min, max, sort, dir, "");
    }

    static String buildUrl(String q, String status, String min, String max, String sort, String dir, String grupo) {
        StringBuilder b = new StringBuilder();
        param(b, "grupo", grupo, "");
        param(b, "q", q, "");
        param(b, "status", status, "all");
        param(b, "min", min, "");
        param(b, "max", max, "");
        param(b, "sort", sort, "name");
        param(b, "dir", dir, "asc");
        return b.isEmpty() ? "/" : "/?" + b;
    }

    /** Codifica o valor inteiro: um grupo como "P&D" ou "A+B" não pode quebrar a URL. */
    private static void param(StringBuilder b, String name, String value, String standard) {
        if (value.equals(standard)) return;
        if (!b.isEmpty()) b.append('&');
        b.append(name).append('=').append(URLEncoder.encode(value, StandardCharsets.UTF_8));
    }

    /** Link do painel (ou do wallboard) já filtrado por um grupo. */
    public String groupUrl(String path, String grupo) {
        return grupo == null || grupo.isEmpty() ? path : path + "?grupo=" + URLEncoder.encode(grupo, StandardCharsets.UTF_8);
    }

    public String groupLabel(String grupo) {
        return DeviceQuery.NO_GROUP.equals(grupo) ? "Sem grupo" : grupo;
    }
}
