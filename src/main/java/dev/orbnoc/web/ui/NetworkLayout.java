package dev.orbnoc.web.ui;

import dev.orbnoc.web.api.Dto;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Posiciona o núcleo e os dispositivos do mapa de rede (hierárquico, radial ou grade). */
public final class NetworkLayout {

    public static final double NODE_W = 168;
    public static final double NODE_H = 76;

    public record Node(String id, String title, String subtitle, String status, double x, double y, boolean core,
                       String statusText, String latency, String checked, String meta) {
        public String transform() {
            return String.format(Locale.ROOT, "translate(%.1f %.1f)", x, y);
        }
    }

    public record Edge(String path, String status) {}

    public record Layout(List<Node> nodes, List<Edge> edges, double minX, double minY, double width, double height) {
        public String viewBox() {
            return String.format(Locale.ROOT, "%.0f %.0f %.0f %.0f", minX, minY, width, height);
        }
    }

    private NetworkLayout() {}

    public static String normalizeMode(String mode) {
        return "radial".equals(mode) || "grid".equals(mode) ? mode : "hierarchical";
    }

    public static Layout build(
            List<Dto.DeviceOut> devices, String mode, String coreTitle, String coreSubtitle, ViewHelper fmt) {
        int n = devices.size();
        List<Node> nodes = new ArrayList<>();
        double coreX;
        double coreY;
        double[][] pos = new double[n][2];
        switch (normalizeMode(mode)) {
            case "radial" -> {
                double radius = Math.max(240, n * 30.0);
                coreX = 0;
                coreY = 0;
                for (int i = 0; i < n; i++) {
                    double angle = 2 * Math.PI * i / Math.max(1, n) - Math.PI / 2;
                    pos[i][0] = coreX + radius * Math.cos(angle);
                    pos[i][1] = coreY + radius * Math.sin(angle) * 0.8;
                }
            }
            case "grid" -> {
                int cols = 4;
                coreX = 0;
                coreY = 0;
                for (int i = 0; i < n; i++) {
                    int idx = i + 1; // a célula 0 é o núcleo
                    pos[i][0] = (idx % cols) * (NODE_W + 36);
                    pos[i][1] = (idx / cols) * (NODE_H + 44);
                }
            }
            default -> {
                coreX = (tree(devices, pos) - 1) * (NODE_W + 28) / 2;
                coreY = 0;
            }
        }
        nodes.add(new Node("core", coreTitle, coreSubtitle, "core", coreX, coreY, true, "Núcleo", "", "", "Monitor"));
        List<Edge> edges = new ArrayList<>();
        boolean vertical = "hierarchical".equals(normalizeMode(mode));
        Map<Long, Integer> index = index(devices);
        for (int i = 0; i < n; i++) {
            Dto.DeviceOut d = devices.get(i);
            Integer parent = index.get(d.parentId());
            double fromX = parent == null ? coreX : pos[parent][0];
            double fromY = parent == null ? coreY : pos[parent][1];
            nodes.add(new Node(
                    "d" + d.id(), d.name(), d.ip() + (d.location() == null ? "" : " · " + d.location()), d.status(),
                    pos[i][0], pos[i][1], false, fmt.statusLabel(d.status()), fmt.ms(d.latency()), fmt.ago(d.lastCheck()),
                    fmt.ms(d.latency())));
            edges.add(new Edge(edge(fromX, fromY, pos[i][0], pos[i][1], vertical), d.status()));
        }
        double minX = Double.MAX_VALUE;
        double minY = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE;
        double maxY = -Double.MAX_VALUE;
        for (Node node : nodes) {
            minX = Math.min(minX, node.x());
            minY = Math.min(minY, node.y());
            maxX = Math.max(maxX, node.x() + NODE_W);
            maxY = Math.max(maxY, node.y() + NODE_H);
        }
        double pad = 40;
        return new Layout(nodes, edges, minX - pad, minY - pad, maxX - minX + 2 * pad, maxY - minY + 2 * pad);
    }

    private static Map<Long, Integer> index(List<Dto.DeviceOut> devices) {
        Map<Long, Integer> index = new HashMap<>();
        for (int i = 0; i < devices.size(); i++) index.put(devices.get(i).id(), i);
        return index;
    }

    /**
     * Posiciona cada dependente abaixo do seu pai. As árvores ficam lado a lado e quebram de linha a
     * cada 6 colunas; sem dependências o resultado é uma grade. Devolve o número de colunas usadas.
     */
    private static int tree(List<Dto.DeviceOut> devices, double[][] pos) {
        Map<Long, Integer> index = index(devices);
        List<List<Integer>> children = new ArrayList<>();
        for (int i = 0; i < devices.size(); i++) children.add(new ArrayList<>());
        List<Integer> roots = new ArrayList<>();
        for (int i = 0; i < devices.size(); i++) {
            Integer parent = index.get(devices.get(i).parentId());
            if (parent == null) roots.add(i);
            else children.get(parent).add(i);
        }
        int column = 0;
        int used = 1;
        double top = 170;
        double bottom = 170;
        for (int root : roots) {
            int width = leaves(root, children);
            if (column > 0 && column + width > 6) {
                column = 0;
                top = bottom;
            }
            bottom = Math.max(bottom, place(root, column, top, children, pos));
            column += width;
            used = Math.max(used, column);
        }
        return used;
    }

    private static int leaves(int node, List<List<Integer>> children) {
        int total = 0;
        for (int child : children.get(node)) total += leaves(child, children);
        return Math.max(1, total);
    }

    /** Devolve a coordenada y onde a próxima linha de árvores pode começar. */
    private static double place(int node, int column, double y, List<List<Integer>> children, double[][] pos) {
        double step = NODE_H + 52;
        pos[node][0] = (column + (leaves(node, children) - 1) / 2.0) * (NODE_W + 28);
        pos[node][1] = y;
        double bottom = y + step;
        for (int child : children.get(node)) {
            bottom = Math.max(bottom, place(child, column, y + step, children, pos));
            column += leaves(child, children);
        }
        return bottom;
    }

    private static String edge(double cx, double cy, double x, double y, boolean vertical) {
        double sx = cx + NODE_W / 2;
        double tx = x + NODE_W / 2;
        if (vertical) {
            double sy = cy + NODE_H;
            double mid = sy + (y - sy) / 2;
            return String.format(Locale.ROOT, "M%.1f %.1f C%.1f %.1f %.1f %.1f %.1f %.1f", sx, sy, sx, mid, tx, mid, tx, y);
        }
        double sy = cy + NODE_H / 2;
        double ty = y + NODE_H / 2;
        double mx = (sx + tx) / 2;
        return String.format(Locale.ROOT, "M%.1f %.1f C%.1f %.1f %.1f %.1f %.1f %.1f", sx, sy, mx, sy, mx, ty, tx, ty);
    }
}
