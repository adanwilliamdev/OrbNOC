package dev.orbnoc.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Servidor de saída de e-mail, definido pelo administrador no {@code .env}. TLS é obrigatório:
 * {@code security} escolhe entre {@code starttls} (porta 587) e {@code ssl} (porta 465); não existe
 * opção de texto puro.
 */
@ConfigurationProperties(prefix = "orbnoc.smtp")
public record SmtpProperties(
        String host, int port, String username, String password, String from, String security, int digestSeconds) {

    public SmtpProperties {
        security = security == null || security.isBlank() ? "starttls" : security.strip().toLowerCase(java.util.Locale.ROOT);
        if (!security.equals("starttls") && !security.equals("ssl")) {
            throw new IllegalStateException("SMTP_SECURITY deve ser starttls ou ssl");
        }
        if (port == 0) port = security.equals("ssl") ? 465 : 587;
        if (digestSeconds == 0) digestSeconds = 300;
        if (digestSeconds < 60 || digestSeconds > 3600) {
            throw new IllegalStateException("SMTP_DIGEST_SECONDS deve estar entre 60 e 3600");
        }
        if (host != null && !host.isBlank() && (from == null || from.isBlank())) {
            throw new IllegalStateException("SMTP_FROM é obrigatório quando SMTP_HOST está definido");
        }
    }

    public boolean configured() {
        return host != null && !host.isBlank();
    }

    @Override
    public String toString() {
        return "SmtpProperties[host=" + host + ", port=" + port + ", security=" + security + "]";
    }
}
