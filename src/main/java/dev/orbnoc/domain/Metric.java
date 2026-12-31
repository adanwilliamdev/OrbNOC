package dev.orbnoc.domain;

import java.time.Instant;

public class Metric {

    private Long id;

    private Long deviceId;

    private Instant recordedAt = Instant.now();

    private boolean ok;

    private Double latency;

    private Double jitter;

    private Double packetLoss;

    /** Colhida durante manutenção: não conta para o SLA. */
    private boolean maintenance;

    public Metric() {}

    public boolean isMaintenance() { return maintenance; }
    public void setMaintenance(boolean maintenance) { this.maintenance = maintenance; }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getDeviceId() { return deviceId; }
    public void setDeviceId(Long deviceId) { this.deviceId = deviceId; }

    public Instant getRecordedAt() { return recordedAt; }
    public void setRecordedAt(Instant recordedAt) { this.recordedAt = recordedAt; }

    public boolean isOk() { return ok; }
    public void setOk(boolean ok) { this.ok = ok; }

    public Double getLatency() { return latency; }
    public void setLatency(Double latency) { this.latency = latency; }

    public Double getJitter() { return jitter; }
    public void setJitter(Double jitter) { this.jitter = jitter; }

    public Double getPacketLoss() { return packetLoss; }
    public void setPacketLoss(Double packetLoss) { this.packetLoss = packetLoss; }

}
