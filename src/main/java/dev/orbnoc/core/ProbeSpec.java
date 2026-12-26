package dev.orbnoc.core;

/**
 * Tudo o que uma sonda avançada precisa. {@code address} é o IP já resolvido e validado (a conexão
 * vai sempre para ele, o que evita DNS rebinding); {@code host} é o nome original, usado só no SNI,
 * na verificação do certificado e no cabeçalho {@code Host}.
 */
public record ProbeSpec(
        String type,
        String host,
        String address,
        Integer port,
        String path,
        String expectedStatus,
        String keyword,
        String dnsRecordType,
        String dnsExpected,
        double timeoutSeconds) {

    /** Tipos tratados por {@link ServiceProbes}; icmp e tcp continuam no {@link Prober}. */
    public static boolean isAdvanced(String type) {
        return "http".equals(type) || "https".equals(type) || "ssl".equals(type) || "dns".equals(type) || "snmp".equals(type);
    }
}
