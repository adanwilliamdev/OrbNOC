package dev.orbnoc.core;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/** CSV mínimo (RFC 4180), com separador {@code ;} ou {@code ,}. */
public final class Csv {

    private Csv() {}

    public static List<List<String>> parse(String text) {
        String s = text.startsWith("\uFEFF") ? text.substring(1) : text;
        String header = s.lines().findFirst().orElse("");
        char separator = count(header, ';') >= count(header, ',') ? ';' : ',';
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (quoted) {
                if (c != '"') cell.append(c);
                else if (i + 1 < s.length() && s.charAt(i + 1) == '"') cell.append(s.charAt(++i));
                else quoted = false;
            } else if (c == '"') {
                quoted = true;
            } else if (c == separator) {
                row.add(unguard(cell));
            } else if (c == '\n') {
                row.add(unguard(cell));
                rows.add(row);
                row = new ArrayList<>();
            } else if (c != '\r') {
                cell.append(c);
            }
        }
        if (cell.length() > 0 || !row.isEmpty()) {
            row.add(unguard(cell));
            rows.add(row);
        }
        rows.removeIf(r -> r.stream().allMatch(String::isBlank));
        return rows;
    }

    /** Células que começam como fórmula ganham um apóstrofo, para a planilha não as executar. */
    public static String line(List<String> cells) {
        return cells.stream()
                .map(v -> v == null ? "" : v)
                .map(v -> !v.isEmpty() && "=+-@".indexOf(v.charAt(0)) >= 0 ? "'" + v : v)
                .map(v -> "\"" + v.replace("\"", "\"\"") + "\"")
                .collect(Collectors.joining(";"));
    }

    private static String unguard(StringBuilder cell) {
        String v = cell.toString().strip();
        cell.setLength(0);
        return v.length() > 1 && v.charAt(0) == '\'' && "=+-@".indexOf(v.charAt(1)) >= 0 ? v.substring(1) : v;
    }

    private static long count(String s, char c) {
        return s.chars().filter(x -> x == c).count();
    }
}
