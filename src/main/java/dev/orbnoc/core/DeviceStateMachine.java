package dev.orbnoc.core;

import dev.orbnoc.domain.Device;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Máquina de estados de um dispositivo (sem I/O — fácil de testar).
 *
 * <p>Estados: unknown, online, offline. Só vira offline após {@code failureThreshold} falhas
 * seguidas (elimina o falso alarme de uma perda isolada). Cada mudança gera uma transição;
 * alertas só saem quando algo muda, nunca a cada rodada.
 */
public final class DeviceStateMachine {

    /** Amostras usadas em média/jitter/perda. */
    public static final int WINDOW = 10;

    /** Sucessos seguidos necessários para sair de offline (evita "recuperou" a cada resposta isolada). */
    public static final int RECOVERY_SUCCESSES = 2;

    /** Amostras seguidas acima/abaixo do limite para abrir/fechar um alerta de latência. */
    public static final int SLA_CONFIRMATIONS = 2;

    /** Histerese: a latência só "normaliza" abaixo deste percentual do limite (evita oscilar na borda). */
    public static final double SLA_RECOVERY_RATIO = 0.9;

    /** Certificado com poucos dias: abaixo disto o alerta sobe de "warning" para "error". */
    public static final int CERT_CRITICAL_DAYS = 7;

    /**
     * kind: offline | recovered | sla_breach | sla_recovered | cert_expiring | cert_renewed;
     * severity: error | success | warning | info.
     */
    public record Transition(String kind, String severity, String message) {}

    private DeviceStateMachine() {}

    /** Quantas amostras válidas (não nulas) há no fim da lista, contando a partir da mais recente. */
    private static int trailingSuccesses(List<Double> samples) {
        return trailingMatching(samples, v -> true);
    }

    private static int trailingMatching(List<Double> samples, java.util.function.Predicate<Double> test) {
        int n = 0;
        for (int i = samples.size() - 1; i >= 0; i--) {
            Double v = samples.get(i);
            if (v == null || !test.test(v)) break;
            n++;
        }
        return n;
    }

    /** Atualiza {@code device} in-place. {@code recent} = amostras anteriores (cronológicas), sem esta. */
    public static List<Transition> apply(Device device, ProbeResult result, List<Double> recent, Instant now) {
        List<Transition> transitions = new ArrayList<>();
        String previous = device.getStatus();

        List<Double> samples = new ArrayList<>(recent);
        samples.add(result.ok() ? result.latencyMs() : null);
        if (samples.size() > WINDOW) samples = new ArrayList<>(samples.subList(samples.size() - WINDOW, samples.size()));
        Stats.WindowStats stats = Stats.windowStats(samples);

        device.setLastCheck(now);
        device.setLatency(result.ok() ? result.latencyMs() : null);
        device.setAvgLatency(stats.avgLatency());
        device.setMinLatency(stats.minLatency());
        device.setMaxLatency(stats.maxLatency());
        device.setJitter(stats.jitter());
        device.setPacketLoss(stats.packetLoss());
        if (result.ok()) {
            device.setLastError(null);
        } else {
            String error = result.error() == null || result.error().isEmpty() ? "sem resposta" : result.error();
            device.setLastError(error.length() > 255 ? error.substring(0, 255) : error);
        }

        if (result.ok()) {
            device.setConsecutiveFailures(0);
            if ("offline".equals(previous)) {
                // Só volta depois de RECOVERY_SUCCESSES sucessos seguidos (esta amostra + as anteriores).
                if (trailingSuccesses(samples) >= RECOVERY_SUCCESSES) {
                    device.setStatus("online");
                    device.setLastStatusChange(now);
                    transitions.add(new Transition("recovered", "success", "Host voltou a responder normalmente."));
                }
            } else if (!"online".equals(previous)) {
                device.setStatus("online");
                device.setLastStatusChange(now);
            }
        } else {
            device.setConsecutiveFailures(device.getConsecutiveFailures() + 1);
            if (device.getConsecutiveFailures() >= device.getFailureThreshold() && !"offline".equals(previous)) {
                device.setStatus("offline");
                device.setLastStatusChange(now);
                device.setSlaBreached(false);
                int n = device.getConsecutiveFailures();
                transitions.add(new Transition(
                        "offline",
                        "error",
                        "Host não está respondendo (após " + n + " " + (n == 1 ? "falha" : "falhas seguidas") + ")."));
            }
        }

        if (result.httpStatus() != null) device.setLastHttpStatus(result.httpStatus());
        certificate(device, result, transitions);

        Integer threshold = device.getSlaThresholdMs();
        Double latency = device.getLatency();
        if (threshold != null && threshold > 0 && result.ok() && latency != null) {
            double recoveryLimit = threshold * SLA_RECOVERY_RATIO;
            boolean confirmedAbove = trailingMatching(samples, v -> v > threshold) >= SLA_CONFIRMATIONS;
            boolean confirmedBelow = trailingMatching(samples, v -> v <= recoveryLimit) >= SLA_CONFIRMATIONS;
            if (confirmedAbove && !device.isSlaBreached()) {
                device.setSlaBreached(true);
                transitions.add(new Transition(
                        "sla_breach",
                        "warning",
                        String.format(
                                Locale.ROOT,
                                "Limite de latência excedido: %.0f ms (limite %d ms, excedente %.0f ms).",
                                latency, threshold, latency - threshold)));
            } else if (confirmedBelow && device.isSlaBreached()) {
                device.setSlaBreached(false);
                transitions.add(new Transition(
                        "sla_recovered",
                        "info",
                        String.format(Locale.ROOT, "Latência de volta ao limite: %.0f ms (limite %d ms).", latency, threshold)));
            }
        } else if (threshold == null || threshold <= 0) {
            device.setSlaBreached(false);
        }
        return transitions;
    }

    /** Alerta de certificado perto de vencer (abre uma vez, fecha quando renovado). */
    private static void certificate(Device device, ProbeResult result, List<Transition> transitions) {
        Integer left = result.certDaysLeft();
        if (left != null) device.setCertDaysLeft(left);
        Integer warn = device.getCertWarnDays();
        if (warn == null || warn <= 0) {
            device.setCertAlerted(false);
            return;
        }
        if (left == null) return; // esta sonda não leu o certificado; mantém o estado atual
        if (left <= warn && !device.isCertAlerted()) {
            device.setCertAlerted(true);
            String severity = left <= CERT_CRITICAL_DAYS ? "error" : "warning";
            String message = left < 0
                    ? "Certificado SSL expirado há " + (-left) + (left == -1 ? " dia." : " dias.")
                    : "Certificado SSL expira em " + left + (left == 1 ? " dia." : " dias.");
            transitions.add(new Transition("cert_expiring", severity, message));
        } else if (left > warn && device.isCertAlerted()) {
            device.setCertAlerted(false);
            transitions.add(new Transition(
                    "cert_renewed", "success", "Certificado SSL renovado: " + left + " dias restantes."));
        }
    }
}
