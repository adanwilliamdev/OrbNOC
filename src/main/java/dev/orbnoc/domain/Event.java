package dev.orbnoc.domain;

import java.time.Instant;

public class Event {

    private Long id;

    /** Se preenchido, notifica só este canal (telegram, webhook ou email). */
    private String notifyChannel;

    public String getNotifyChannel() { return notifyChannel; }
    public void setNotifyChannel(String notifyChannel) { this.notifyChannel = notifyChannel; }

    private Long userId;

    private Long deviceId;

    private String kind;

    private String severity;

    private String message;

    private Instant createdAt = Instant.now();

    private Instant acknowledgedAt;

    /** Ainda precisa ser entregue aos canais de notificação (fila gravada junto com o evento). */
    private boolean notifyPending;

    public Event() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }

    public Long getDeviceId() { return deviceId; }
    public void setDeviceId(Long deviceId) { this.deviceId = deviceId; }

    public String getKind() { return kind; }
    public void setKind(String kind) { this.kind = kind; }

    public String getSeverity() { return severity; }
    public void setSeverity(String severity) { this.severity = severity; }

    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

    public Instant getAcknowledgedAt() { return acknowledgedAt; }
    public void setAcknowledgedAt(Instant acknowledgedAt) { this.acknowledgedAt = acknowledgedAt; }

    public boolean isNotifyPending() { return notifyPending; }
    public void setNotifyPending(boolean notifyPending) { this.notifyPending = notifyPending; }

}
