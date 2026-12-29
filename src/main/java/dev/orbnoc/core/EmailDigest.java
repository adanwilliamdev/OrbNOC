package dev.orbnoc.core;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;

/** Texto do e-mail agrupado (puro, para ser testável). */
public final class EmailDigest {

    public record Item(String kind, String device, String host, String message, Instant at) {}

    static final int MAX_LINES = 100;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd/MM HH:mm:ss").withZone(ZoneOffset.UTC);

    private EmailDigest() {}

    public static String subject(List<Item> items) {
        if (items.size() == 1) {
            Item i = items.get(0);
            return oneLine("OrbNOC: " + label(i.kind()) + " — " + name(i));
        }
        long offline = items.stream().filter(i -> "offline".equals(i.kind())).count();
        return "OrbNOC: " + items.size() + " alertas" + (offline > 0 ? " (" + offline + " offline)" : "");
    }

    public static String body(List<Item> items) {
        StringBuilder sb = new StringBuilder();
        for (Item i : items.subList(0, Math.min(items.size(), MAX_LINES))) {
            sb.append(TIME.format(i.at())).append(" UTC · ").append(label(i.kind())).append(" · ").append(oneLine(name(i)));
            if (i.host() != null) sb.append(" (").append(oneLine(i.host())).append(')');
            sb.append('\n').append("    ").append(oneLine(i.message())).append('\n');
        }
        if (items.size() > MAX_LINES) {
            sb.append("\n… e mais ").append(items.size() - MAX_LINES).append(" alertas. Veja todos no painel.\n");
        }
        return sb.toString();
    }

    private static String name(Item i) {
        return i.device() == null ? "dispositivo removido" : i.device();
    }

    private static String oneLine(String text) {
        return text == null ? "" : text.replaceAll("[\\r\\n]+", " ");
    }

    private static String label(String kind) {
        return switch (kind) {
            case "offline" -> "OFFLINE";
            case "recovered" -> "RECUPERADO";
            case "sla_breach" -> "LATÊNCIA ALTA";
            case "sla_recovered" -> "LATÊNCIA NORMALIZADA";
            case "cert_expiring" -> "CERTIFICADO A VENCER";
            case "cert_renewed" -> "CERTIFICADO RENOVADO";
            default -> "AVISO";
        };
    }
}
