package dev.orbnoc.core;

/**
 * Resultado de uma sonda de disponibilidade. {@code method}: icmp | tcp | http | https | ssl | dns.
 *
 * <p>{@code httpStatus} (checagens HTTP) e {@code certDaysLeft} (HTTPS/SSL: dias até o certificado
 * vencer) são opcionais e ficam nulos nas demais sondas.
 */
public record ProbeResult(
        boolean ok, Double latencyMs, String method, Integer port, String error, Integer httpStatus, Integer certDaysLeft) {

    /** Construtor das sondas simples (ICMP/TCP), sem dados de HTTP ou certificado. */
    public ProbeResult(boolean ok, Double latencyMs, String method, Integer port, String error) {
        this(ok, latencyMs, method, port, error, null, null);
    }

    public static ProbeResult fail(String method, Integer port, String error) {
        return new ProbeResult(false, null, method, port, error);
    }
}
