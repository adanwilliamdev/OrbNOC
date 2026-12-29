package dev.orbnoc.web.api;

import com.fasterxml.jackson.annotation.JsonProperty;
import dev.orbnoc.domain.Device;
import dev.orbnoc.domain.Event;
import dev.orbnoc.domain.Metric;
import dev.orbnoc.domain.User;
import java.time.Instant;
import java.util.List;

/** Contratos JSON da API (campos em snake_case via configuração global do Jackson). */
public final class Dto {

    private Dto() {}

    // ---- saída -------------------------------------------------------------------------------

    public record UserOut(Long id, String username, String email, String role, @JsonProperty("is_active") boolean active) {
        public static UserOut from(User u) {
            return new UserOut(u.getId(), u.getUsername(), u.getEmail(), u.getRole(), u.isActive());
        }
    }

    public record UserAdminOut(
            Long id,
            String username,
            String email,
            String role,
            @JsonProperty("is_active") boolean active,
            Instant createdAt,
            Instant lastLogin) {
        public static UserAdminOut from(User u) {
            return new UserAdminOut(
                    u.getId(), u.getUsername(), u.getEmail(), u.getRole(), u.isActive(), u.getCreatedAt(), u.getLastLogin());
        }
    }

    public record AuthOut(boolean success, UserOut user) {
        public static AuthOut of(User u) {
            return new AuthOut(true, UserOut.from(u));
        }
    }

    public record DeviceOut(
            Long id,
            String name,
            String ip,
            String location,
            String checkType,
            Integer port,
            int intervalSeconds,
            int failureThreshold,
            Integer slaThresholdMs,
            boolean slaBreached,
            String status,
            Double latency,
            Double avgLatency,
            Double minLatency,
            Double maxLatency,
            Double jitter,
            Double packetLoss,
            String lastError,
            Instant lastCheck,
            Instant lastStatusChange,
            Instant createdAt,
            Long parentId,
            Instant maintenanceUntil,
            String httpPath,
            String expectedStatus,
            String keyword,
            String dnsRecordType,
            String dnsExpected,
            Integer certWarnDays,
            Integer certDaysLeft,
            Integer lastHttpStatus,
            String groupName) {
        public static DeviceOut from(Device d) {
            return new DeviceOut(
                    d.getId(), d.getName(), d.getIp(), d.getLocation(), d.getCheckType(), d.getPort(),
                    d.getIntervalSeconds(), d.getFailureThreshold(), d.getSlaThresholdMs(), d.isSlaBreached(),
                    d.getStatus(), d.getLatency(), d.getAvgLatency(), d.getMinLatency(), d.getMaxLatency(),
                    d.getJitter(), d.getPacketLoss(), d.getLastError(), d.getLastCheck(), d.getLastStatusChange(),
                    d.getCreatedAt(), d.getParentId(), d.getMaintenanceUntil(), d.getHttpPath(),
                    d.getExpectedStatus(),
                    "snmp".equals(d.getCheckType()) ? null : d.getKeyword(), // comunidade SNMP é segredo
                    d.getDnsRecordType(), d.getDnsExpected(),
                    d.getCertWarnDays(), d.getCertDaysLeft(), d.getLastHttpStatus(), d.getGroupName());
        }
    }

    public record DevicePingOut(
            Long id, String name, String ip, String status, Double latencyMs, String method, String error, Instant timestamp) {}

    public record MetricOut(
            Long id, Long deviceId, boolean ok, Double latency, Double jitter, Double packetLoss, Instant recordedAt) {
        public static MetricOut from(Metric m) {
            return new MetricOut(
                    m.getId(), m.getDeviceId(), m.isOk(), m.getLatency(), m.getJitter(), m.getPacketLoss(), m.getRecordedAt());
        }
    }

    public record EventOut(
            Long id, Long deviceId, String kind, String severity, String message, Instant createdAt, Instant acknowledgedAt) {
        public static EventOut from(Event e) {
            return new EventOut(
                    e.getId(), e.getDeviceId(), e.getKind(), e.getSeverity(), e.getMessage(), e.getCreatedAt(), e.getAcknowledgedAt());
        }
    }

    public record TelegramOut(boolean enabled, String chatId, boolean botTokenSet, Boolean testSent, String testError) {}

    /** Estado do webhook; a URL nunca é devolvida (pode conter o segredo do canal). */
    public record WebhookOut(boolean enabled, String flavor, boolean urlSet, Boolean testSent, String testError) {}

    /** {@code available}: o administrador configurou o SMTP. */
    public record EmailOut(boolean available, boolean enabled, String recipient, Boolean testSent, String testError) {}

    public record MaintenanceOut(
            long id, Long deviceId, String groupName, List<Integer> days, String start, int durationMinutes,
            String timezone) {}

    public record TwoFactorStatus(boolean enabled, int recoveryCodesLeft) {}

    /** {@code qrPath}: desenho SVG do QR code num quadro de {@code qrSize} unidades. */
    public record TwoFactorSetup(String secret, String uri, int qrSize, String qrPath) {}

    // ---- entrada -----------------------------------------------------------------------------

    public record LoginIn(String username, String password, String code) {}

    public record TwoFactorIn(String password, String code) {}

    public record PasswordChangeIn(String currentPassword, String newPassword) {}


    public record RegisterIn(String username, String email, String password) {}

    public record UserCreateIn(String username, String email, String password, String role) {}

    public record DeviceCreateIn(
            String name,
            String ip,
            String location,
            String checkType,
            Integer port,
            Integer intervalSeconds,
            Integer failureThreshold,
            Integer slaThresholdMs,
            String httpPath,
            String expectedStatus,
            String keyword,
            String dnsRecordType,
            String dnsExpected,
            Integer certWarnDays,
            String groupName) {

        /** Forma curta (ICMP/TCP), mantida para quem cria dispositivos sem os campos novos. */
        public DeviceCreateIn(
                String name,
                String ip,
                String location,
                String checkType,
                Integer port,
                Integer intervalSeconds,
                Integer failureThreshold,
                Integer slaThresholdMs) {
            this(name, ip, location, checkType, port, intervalSeconds, failureThreshold, slaThresholdMs,
                    null, null, null, null, null, null, null);
        }
    }

    public record PortCheckIn(Integer port) {}

    public record TelegramIn(Boolean enabled, String botToken, String chatId) {}

    /** {@code flavor}: slack | discord | generic. */
    public record WebhookIn(Boolean enabled, String url, String flavor) {}

    /** {@code days}: 1 = segunda ... 7 = domingo; {@code start}: HH:mm no fuso informado. */
    public record MaintenanceIn(
            Long deviceId, String groupName, List<Integer> days, String start, Integer durationMinutes, String timezone) {}

    public record EmailIn(Boolean enabled, String recipient) {}

    public record SlaConfigIn(Long deviceId, Integer thresholdMs) {}

    public record PingIn(String host, Integer count) {}

    public record TracerouteIn(String host, Integer maxHops) {}

    public record PortsIn(String host, List<Integer> ports) {}

    public record DnsIn(String domain, String recordType) {}

    public record FullDiagnosticIn(String host, List<Integer> ports) {}
}
