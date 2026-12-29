package dev.orbnoc.web.ui;

import dev.orbnoc.web.api.Dto;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/** Filtro, ordenação e estatísticas da lista de dispositivos (aplicados no servidor). */
public final class DeviceQuery {

    /** Valor de {@code ?grupo=} que seleciona os dispositivos sem grupo. */
    public static final String NO_GROUP = "__sem_grupo__";

    public record GroupStats(String key, String label, int total, int online, int offline, int unknown) {}

    public record Params(String q, String status, String min, String max, String sort, String dir, String grupo) {
        public static Params of(String q, String status, String min, String max, String sort, String dir) {
            return of(q, status, min, max, sort, dir, "");
        }

        public static Params of(String q, String status, String min, String max, String sort, String dir, String grupo) {
            String st = List.of("online", "offline", "unknown").contains(status) ? status : "all";
            String s = List.of("name", "ip", "status", "latency", "checked").contains(sort) ? sort : "name";
            return new Params(q == null ? "" : q.strip(), st, min == null ? "" : min.strip(), max == null ? "" : max.strip(),
                    s, "desc".equals(dir) ? "desc" : "asc", grupo == null ? "" : grupo.strip());
        }

        public boolean hasAdvancedFilters() {
            return !min.isEmpty() || !max.isEmpty();
        }

        public boolean active() {
            return !q.isEmpty() || !"all".equals(status) || hasAdvancedFilters() || !grupo.isEmpty();
        }

        /** Link que preserva busca, faixa e ordenação trocando só o filtro de status. */
        public String filterUrl(String newStatus) {
            return ViewHelper.buildUrl(q, newStatus, min, max, sort, dir, grupo);
        }

        /** Link de ordenação por coluna; clicar de novo na coluna ativa inverte a direção. */
        public String sortUrl(String field) {
            String d = field.equals(sort) && "asc".equals(dir) ? "desc" : "asc";
            return ViewHelper.buildUrl(q, status, min, max, field, d, grupo);
        }
    }

    public record Stats(int total, int online, int offline, int unknown, int availability, Double avgLatency) {}

    private DeviceQuery() {}

    /** Dispositivos do grupo pedido; vazio = todos, {@link #NO_GROUP} = os que não têm grupo. */
    public static List<Dto.DeviceOut> inGroup(List<Dto.DeviceOut> devices, String grupo) {
        if (grupo == null || grupo.isEmpty()) return devices;
        if (NO_GROUP.equals(grupo)) return devices.stream().filter(d -> d.groupName() == null).toList();
        return devices.stream().filter(d -> grupo.equals(d.groupName())).toList();
    }

    /**
     * Totais por grupo, em ordem alfabética, com "Sem grupo" por último. Lista vazia se ninguém usa grupos
     * (não há o que filtrar).
     */
    public static List<GroupStats> groups(List<Dto.DeviceOut> devices) {
        Collator collator = Collator.getInstance(Locale.forLanguageTag("pt-BR"));
        Map<String, List<Dto.DeviceOut>> byName = new TreeMap<>((a, b) -> {
            int c = collator.compare(a, b);
            return c != 0 ? c : a.compareTo(b); // nomes diferentes nunca se fundem
        });
        List<Dto.DeviceOut> loose = new ArrayList<>();
        for (Dto.DeviceOut d : devices) {
            if (d.groupName() == null) loose.add(d);
            else byName.computeIfAbsent(d.groupName(), k -> new ArrayList<>()).add(d);
        }
        List<GroupStats> result = new ArrayList<>();
        if (byName.isEmpty()) return result;
        byName.forEach((name, list) -> result.add(groupStats(name, name, list)));
        if (!loose.isEmpty()) result.add(groupStats(NO_GROUP, "Sem grupo", loose));
        return result;
    }

    private static GroupStats groupStats(String key, String label, List<Dto.DeviceOut> list) {
        Stats s = stats(list);
        return new GroupStats(key, label, s.total(), s.online(), s.offline(), s.unknown());
    }

    public static Stats stats(List<Dto.DeviceOut> devices) {
        int online = 0;
        int offline = 0;
        int unknown = 0;
        double sum = 0;
        int withLatency = 0;
        for (Dto.DeviceOut d : devices) {
            switch (d.status()) {
                case "online" -> {
                    online++;
                    if (d.latency() != null) {
                        sum += d.latency();
                        withLatency++;
                    }
                }
                case "offline" -> offline++;
                default -> unknown++;
            }
        }
        int known = online + offline;
        int availability = known == 0 ? 0 : (int) Math.round((double) online / known * 100);
        return new Stats(devices.size(), online, offline, unknown, availability, withLatency == 0 ? null : sum / withLatency);
    }

    public static List<Dto.DeviceOut> apply(List<Dto.DeviceOut> devices, Params p) {
        String needle = p.q().toLowerCase(Locale.ROOT);
        Double min = parse(p.min());
        Double max = parse(p.max());
        List<Dto.DeviceOut> filtered = inGroup(devices, p.grupo()).stream()
                .filter(d -> needle.isEmpty()
                        || d.name().toLowerCase(Locale.ROOT).contains(needle)
                        || d.ip().toLowerCase(Locale.ROOT).contains(needle)
                        || (d.location() != null && d.location().toLowerCase(Locale.ROOT).contains(needle))
                        || (d.groupName() != null && d.groupName().toLowerCase(Locale.ROOT).contains(needle)))
                .filter(d -> "all".equals(p.status()) || p.status().equals(d.status()))
                .filter(d -> min == null || (d.latency() != null && d.latency() >= min))
                .filter(d -> max == null || (d.latency() != null && d.latency() <= max))
                .toList();
        Collator collator = Collator.getInstance(Locale.forLanguageTag("pt-BR"));
        collator.setStrength(Collator.PRIMARY);
        boolean desc = "desc".equals(p.dir());
        Comparator<Dto.DeviceOut> cmp = switch (p.sort()) {
            case "ip" -> (a, b) -> naturalCompare(a.ip(), b.ip());
            case "status" -> Comparator.comparingInt(d -> statusRank(d.status()));
            case "latency" -> Comparator.comparing(Dto.DeviceOut::latency, Comparator.nullsLast(Comparator.naturalOrder()));
            case "checked" -> Comparator.comparing(Dto.DeviceOut::lastCheck, Comparator.nullsLast(Comparator.naturalOrder()));
            default -> (a, b) -> collator.compare(a.name(), b.name());
        };
        boolean nullable = "latency".equals(p.sort()) || "checked".equals(p.sort());
        if (desc && !nullable) cmp = cmp.reversed();
        else if (desc) cmp = nullsLastDesc(p.sort());
        return filtered.stream().sorted(cmp).toList();
    }

    /** Em ordem decrescente os vazios continuam no fim. */
    private static Comparator<Dto.DeviceOut> nullsLastDesc(String sort) {
        if ("latency".equals(sort)) {
            return Comparator.comparing(Dto.DeviceOut::latency, Comparator.nullsLast(Comparator.<Double>reverseOrder()));
        }
        return Comparator.comparing(Dto.DeviceOut::lastCheck, Comparator.nullsLast(Comparator.<java.time.Instant>reverseOrder()));
    }

    private static int statusRank(String status) {
        return switch (status) {
            case "offline" -> 0;
            case "unknown" -> 1;
            default -> 2;
        };
    }

    private static Double parse(String text) {
        if (text == null || text.isBlank()) return null;
        try {
            return Double.parseDouble(text.replace(',', '.'));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Comparação "natural": 10.0.0.2 vem antes de 10.0.0.10. */
    public static int naturalCompare(String a, String b) {
        int i = 0;
        int j = 0;
        while (i < a.length() && j < b.length()) {
            char ca = a.charAt(i);
            char cb = b.charAt(j);
            if (Character.isDigit(ca) && Character.isDigit(cb)) {
                int si = i;
                int sj = j;
                while (i < a.length() && Character.isDigit(a.charAt(i))) i++;
                while (j < b.length() && Character.isDigit(b.charAt(j))) j++;
                String na = a.substring(si, i).replaceFirst("^0+(?=.)", "");
                String nb = b.substring(sj, j).replaceFirst("^0+(?=.)", "");
                int c = na.length() != nb.length() ? Integer.compare(na.length(), nb.length()) : na.compareTo(nb);
                if (c != 0) return c;
            } else {
                int c = Character.compare(Character.toLowerCase(ca), Character.toLowerCase(cb));
                if (c != 0) return c;
                i++;
                j++;
            }
        }
        return Integer.compare(a.length() - i, b.length() - j);
    }
}
