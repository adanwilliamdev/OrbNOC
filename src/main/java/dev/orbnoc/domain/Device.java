package dev.orbnoc.domain;

import java.time.Instant;

public class Device {

    private Long id;

    private Long userId;

    private String name;

    private String ip;

    private String location;

    private String checkType = "icmp";

    private Integer port;

    private int intervalSeconds = 30;

    private int failureThreshold = 3;

    private Integer slaThresholdMs;

    private String status = "unknown";

    private int consecutiveFailures = 0;

    private boolean slaBreached = false;

    private Double latency;

    private Double avgLatency;

    private Double minLatency;

    private Double maxLatency;

    private Double jitter;

    private Double packetLoss;

    private String lastError;

    private Instant lastCheck;

    private Instant lastStatusChange;

    private Instant createdAt = Instant.now();

    /** Dispositivo "acima" na topologia: se ele cair, os alertas dos filhos são suprimidos. */
    private Long parentId;

    /** Alertas silenciados (manutenção) até este instante; a checagem continua normalmente. */
    private Instant maintenanceUntil;


    /** Caminho da URL nas checagens http/https (ex.: {@code /saude}); nulo nos demais tipos. */
    private String httpPath;

    /** Status HTTP aceitos, ex.: {@code 200-299,301}; nulo = 200-399. */
    private String expectedStatus;

    /** Texto que precisa aparecer no corpo da resposta (http/https). */
    private String keyword;

    /** Tipo de registro consultado na checagem dns (A, AAAA, CNAME, MX, TXT, NS). */
    private String dnsRecordType;

    /** Valor que a resposta DNS precisa conter; nulo = basta responder. */
    private String dnsExpected;

    /** Avisa quando o certificado tiver este número de dias (ou menos) para vencer. */
    private Integer certWarnDays;

    /** Dias restantes do certificado na última checagem que o leu. */
    private Integer certDaysLeft;

    /** Já existe um alerta de certificado aberto (evita repetir a cada rodada). */
    private boolean certAlerted = false;

    /** Último status HTTP recebido. */
    private Integer lastHttpStatus;

    /** Agrupamento livre (ex.: "Filial SP", "Produção"). */
    private String groupName;

    public Device() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getIp() { return ip; }
    public void setIp(String ip) { this.ip = ip; }

    public String getLocation() { return location; }
    public void setLocation(String location) { this.location = location; }

    public String getCheckType() { return checkType; }
    public void setCheckType(String checkType) { this.checkType = checkType; }

    public Integer getPort() { return port; }
    public void setPort(Integer port) { this.port = port; }

    public int getIntervalSeconds() { return intervalSeconds; }
    public void setIntervalSeconds(int intervalSeconds) { this.intervalSeconds = intervalSeconds; }

    public int getFailureThreshold() { return failureThreshold; }
    public void setFailureThreshold(int failureThreshold) { this.failureThreshold = failureThreshold; }

    public Integer getSlaThresholdMs() { return slaThresholdMs; }
    public void setSlaThresholdMs(Integer slaThresholdMs) { this.slaThresholdMs = slaThresholdMs; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public int getConsecutiveFailures() { return consecutiveFailures; }
    public void setConsecutiveFailures(int consecutiveFailures) { this.consecutiveFailures = consecutiveFailures; }

    public boolean isSlaBreached() { return slaBreached; }
    public void setSlaBreached(boolean slaBreached) { this.slaBreached = slaBreached; }

    public Double getLatency() { return latency; }
    public void setLatency(Double latency) { this.latency = latency; }

    public Double getAvgLatency() { return avgLatency; }
    public void setAvgLatency(Double avgLatency) { this.avgLatency = avgLatency; }

    public Double getMinLatency() { return minLatency; }
    public void setMinLatency(Double minLatency) { this.minLatency = minLatency; }

    public Double getMaxLatency() { return maxLatency; }
    public void setMaxLatency(Double maxLatency) { this.maxLatency = maxLatency; }

    public Double getJitter() { return jitter; }
    public void setJitter(Double jitter) { this.jitter = jitter; }

    public Double getPacketLoss() { return packetLoss; }
    public void setPacketLoss(Double packetLoss) { this.packetLoss = packetLoss; }

    public String getLastError() { return lastError; }
    public void setLastError(String lastError) { this.lastError = lastError; }

    public Instant getLastCheck() { return lastCheck; }
    public void setLastCheck(Instant lastCheck) { this.lastCheck = lastCheck; }

    public Instant getLastStatusChange() { return lastStatusChange; }
    public void setLastStatusChange(Instant lastStatusChange) { this.lastStatusChange = lastStatusChange; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

    public Long getParentId() { return parentId; }
    public void setParentId(Long parentId) { this.parentId = parentId; }

    public Instant getMaintenanceUntil() { return maintenanceUntil; }
    public void setMaintenanceUntil(Instant maintenanceUntil) { this.maintenanceUntil = maintenanceUntil; }


    public String getHttpPath() { return httpPath; }
    public void setHttpPath(String httpPath) { this.httpPath = httpPath; }

    public String getExpectedStatus() { return expectedStatus; }
    public void setExpectedStatus(String expectedStatus) { this.expectedStatus = expectedStatus; }

    public String getKeyword() { return keyword; }
    public void setKeyword(String keyword) { this.keyword = keyword; }

    public String getDnsRecordType() { return dnsRecordType; }
    public void setDnsRecordType(String dnsRecordType) { this.dnsRecordType = dnsRecordType; }

    public String getDnsExpected() { return dnsExpected; }
    public void setDnsExpected(String dnsExpected) { this.dnsExpected = dnsExpected; }

    public Integer getCertWarnDays() { return certWarnDays; }
    public void setCertWarnDays(Integer certWarnDays) { this.certWarnDays = certWarnDays; }

    public Integer getCertDaysLeft() { return certDaysLeft; }
    public void setCertDaysLeft(Integer certDaysLeft) { this.certDaysLeft = certDaysLeft; }

    public boolean isCertAlerted() { return certAlerted; }
    public void setCertAlerted(boolean certAlerted) { this.certAlerted = certAlerted; }

    public Integer getLastHttpStatus() { return lastHttpStatus; }
    public void setLastHttpStatus(Integer lastHttpStatus) { this.lastHttpStatus = lastHttpStatus; }

    public String getGroupName() { return groupName; }
    public void setGroupName(String groupName) { this.groupName = groupName; }

    public boolean inMaintenance(Instant now) {
        return maintenanceUntil != null && maintenanceUntil.isAfter(now);
    }

}
