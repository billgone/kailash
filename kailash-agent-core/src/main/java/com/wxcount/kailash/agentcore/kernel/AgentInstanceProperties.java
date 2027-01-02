/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agentcore.kernel;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import jakarta.annotation.PostConstruct;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

@ConfigurationProperties(prefix = "agent")
public class AgentInstanceProperties {

  private String controlPlaneUrl;

  private String username;

  private String password;

  private String publicBaseUrl;

  private final Snapshot snapshot = new Snapshot();

  private Duration heartbeatInterval = Duration.ofSeconds(10);

  private Duration registerTimeout = Duration.ofSeconds(30);

  private Duration controlPlaneTimeout = Duration.ofSeconds(45);

  private Duration reconnectMinBackoff = Duration.ofSeconds(1);

  private Duration reconnectMaxBackoff = Duration.ofSeconds(5);

  private Duration pingInterval = Duration.ofSeconds(10);

  private Duration pongTimeout = Duration.ofSeconds(30);

  private int maxConcurrentOps = 16;

  private List<Instance> instances = new ArrayList<>();

  private final PoolSwitches pool = new PoolSwitches();

  public static class PoolSwitches {
    private final Layer empty = new Layer();
    private final Layer initialized = new Layer();

    public Layer getEmpty() {
      return empty;
    }

    public Layer getInitialized() {
      return initialized;
    }
  }

  public static class Layer {
    private boolean enabled;

    public boolean isEnabled() {
      return enabled;
    }

    public void setEnabled(boolean enabled) {
      this.enabled = enabled;
    }
  }

  public PoolSwitches getPool() {
    return pool;
  }

  @PostConstruct
  void validate() {
    requireText("agent.control-plane-url", controlPlaneUrl);
    requireText("agent.username", username);
    requireText("agent.password", password);
    validateSharedSections();
    if (controlPlaneTimeout == null
        || controlPlaneTimeout.isZero()
        || controlPlaneTimeout.isNegative()) {
      throw configError("agent.control-plane-timeout must be a positive duration");
    }
    if (registerTimeout == null || registerTimeout.isZero() || registerTimeout.isNegative()) {
      throw configError("agent.register-timeout must be a positive duration");
    }
    if (reconnectMinBackoff == null
        || reconnectMinBackoff.isZero()
        || reconnectMinBackoff.isNegative()) {
      throw configError("agent.reconnect-min-backoff must be a positive duration");
    }
    if (reconnectMaxBackoff == null
        || reconnectMaxBackoff.isZero()
        || reconnectMaxBackoff.isNegative()) {
      throw configError("agent.reconnect-max-backoff must be a positive duration");
    }
    if (reconnectMaxBackoff.compareTo(reconnectMinBackoff) < 0) {
      throw configError("agent.reconnect-max-backoff must be >= agent.reconnect-min-backoff");
    }
    if (pingInterval == null || pingInterval.isZero() || pingInterval.isNegative()) {
      throw configError("agent.ping-interval must be a positive duration");
    }
    if (pongTimeout == null || pongTimeout.isZero() || pongTimeout.isNegative()) {
      throw configError("agent.pong-timeout must be a positive duration");
    }
    if (pongTimeout.compareTo(pingInterval) < 0) {

      throw configError("agent.pong-timeout must be >= agent.ping-interval");
    }
    if (maxConcurrentOps < 1) {

      throw configError("agent.max-concurrent-ops must be a positive integer");
    }
  }

  public void validateSharedSections() {
    if (snapshot.dir == null) {
      throw configError("agent.snapshot.dir must be configured (snapshot payload directory)");
    }
    if (snapshot.maxBytes <= 0) {
      throw configError("agent.snapshot.max-bytes must be a positive number of bytes");
    }
    if (heartbeatInterval == null || heartbeatInterval.isZero() || heartbeatInterval.isNegative()) {
      throw configError("agent.heartbeat-interval must be a positive duration");
    }
    if (instances.isEmpty()) {
      throw configError("agent.instances must declare at least one instance");
    }
    for (Instance instance : instances) {
      instance.validate();
    }

    Map<String, String> seenNames = new ConcurrentHashMap<>();
    Map<String, String> seenEndpoints = new ConcurrentHashMap<>();
    for (Instance instance : instances) {
      String previousName = seenNames.put(instance.getName(), instance.getName());
      if (previousName != null) {
        throw configError("agent.instances duplicate name: " + instance.getName());
      }
      String endpointKey = instance.getCategory() + '\0' + instance.getEndpoint();
      String previousEndpoint = seenEndpoints.put(endpointKey, instance.getName());
      if (previousEndpoint != null) {
        throw configError(
            "agent.instances duplicate endpoint in category "
                + instance.getCategory()
                + ": "
                + instance.getEndpoint()
                + " (declared as "
                + previousEndpoint
                + " and "
                + instance.getName()
                + ")");
      }
    }
  }

  private static void requireText(String name, String value) {
    if (!StringUtils.hasText(value)) {
      throw configError(name + " must be configured");
    }
  }

  private static InternalErrorException configError(String message) {
    return new InternalErrorException(SystemErrorCode.CONFIGURATION_ERROR, message);
  }

  @SuppressFBWarnings(
      value = "DMI_HARDCODED_ABSOLUTE_FILENAME",
      justification =
          "Default directory is intentionally an absolute container path (/data volume"
              + " convention); overridable via configuration")
  public static class Snapshot {

    private Path dir = Path.of("/data/agent-snapshots");

    private long maxBytes = 512L * 1024 * 1024;

    public Path getDir() {
      return dir;
    }

    public void setDir(Path dir) {
      this.dir = dir;
    }

    public long getMaxBytes() {
      return maxBytes;
    }

    public void setMaxBytes(long maxBytes) {
      this.maxBytes = maxBytes;
    }
  }

  public static class Instance {

    private String name;

    private String category;

    private String version;

    private String endpoint;

    private String managementUrl;

    private Integer capacity;

    private String poolEndpoint;

    private PoolDeclaration pool;

    public static class PoolDeclaration {
      private Integer capacity;
      private List<WarmupGroup> warmup = new ArrayList<>();

      public Integer getCapacity() {
        return capacity;
      }

      public void setCapacity(Integer capacity) {
        this.capacity = capacity;
      }

      public List<WarmupGroup> getWarmup() {
        return warmup;
      }

      public void setWarmup(List<WarmupGroup> warmup) {
        this.warmup = warmup;
      }
    }

    public static class WarmupGroup {
      private String schemaSuffix;
      private boolean createSchemaPrivilege;
      private Integer count;

      public String getSchemaSuffix() {
        return schemaSuffix;
      }

      public void setSchemaSuffix(String schemaSuffix) {
        this.schemaSuffix = schemaSuffix;
      }

      public boolean isCreateSchemaPrivilege() {
        return createSchemaPrivilege;
      }

      public void setCreateSchemaPrivilege(boolean createSchemaPrivilege) {
        this.createSchemaPrivilege = createSchemaPrivilege;
      }

      public Integer getCount() {
        return count;
      }

      public void setCount(Integer count) {
        this.count = count;
      }
    }

    public String getPoolEndpoint() {
      return poolEndpoint;
    }

    public void setPoolEndpoint(String poolEndpoint) {
      this.poolEndpoint = poolEndpoint;
    }

    public PoolDeclaration getPool() {
      return pool;
    }

    public void setPool(PoolDeclaration pool) {
      this.pool = pool;
    }

    private String site;

    private Double weight;

    private String adminUsername;

    private String adminPassword;

    private String adminToken;

    private Map<String, String> attributes;

    public void validate() {
      requireText("agent.instances[].name", name);
      requireText("agent.instances[].category", category);
      requireText("agent.instances[].endpoint", endpoint);
      if (capacity == null || capacity < 1) {
        throw configError("agent.instances[" + name + "].capacity must be a positive integer");
      }
      boolean partialUserPass =
          StringUtils.hasText(adminUsername) ^ StringUtils.hasText(adminPassword);
      boolean token = StringUtils.hasText(adminToken);

      if (partialUserPass) {
        throw configError(
            "agent.instances["
                + name
                + "] admin-username and admin-password must be configured together");
      }
      if (token && StringUtils.hasText(adminUsername)) {
        throw configError(
            "agent.instances["
                + name
                + "] admin-token and admin-username/admin-password are mutually exclusive"
                + " (exactly one group)");
      }
    }

    public String getName() {
      return name;
    }

    public void setName(String name) {
      this.name = name;
    }

    public String getCategory() {
      return category;
    }

    public void setCategory(String category) {
      this.category = category;
    }

    public String getVersion() {
      return version;
    }

    public void setVersion(String version) {
      this.version = version;
    }

    public String getEndpoint() {
      return endpoint;
    }

    public void setEndpoint(String endpoint) {
      this.endpoint = endpoint;
    }

    public String getManagementUrl() {
      return managementUrl;
    }

    public void setManagementUrl(String managementUrl) {
      this.managementUrl = managementUrl;
    }

    public Integer getCapacity() {
      return capacity;
    }

    public void setCapacity(Integer capacity) {
      this.capacity = capacity;
    }

    public String getSite() {
      return site;
    }

    public void setSite(String site) {
      this.site = site;
    }

    public Double getWeight() {
      return weight;
    }

    public void setWeight(Double weight) {
      this.weight = weight;
    }

    public String getAdminUsername() {
      return adminUsername;
    }

    public void setAdminUsername(String adminUsername) {
      this.adminUsername = adminUsername;
    }

    public String getAdminPassword() {
      return adminPassword;
    }

    public void setAdminPassword(String adminPassword) {
      this.adminPassword = adminPassword;
    }

    public String getAdminToken() {
      return adminToken;
    }

    public void setAdminToken(String adminToken) {
      this.adminToken = adminToken;
    }

    public Map<String, String> getAttributes() {
      return attributes;
    }

    public void setAttributes(Map<String, String> attributes) {
      this.attributes = attributes;
    }
  }

  public String getControlPlaneUrl() {
    return controlPlaneUrl;
  }

  public void setControlPlaneUrl(String controlPlaneUrl) {
    this.controlPlaneUrl = controlPlaneUrl;
  }

  public String getUsername() {
    return username;
  }

  public void setUsername(String username) {
    this.username = username;
  }

  public String getPassword() {
    return password;
  }

  public void setPassword(String password) {
    this.password = password;
  }

  public String getPublicBaseUrl() {
    return publicBaseUrl;
  }

  public void setPublicBaseUrl(String publicBaseUrl) {
    this.publicBaseUrl = publicBaseUrl;
  }

  public Snapshot getSnapshot() {
    return snapshot;
  }

  public Duration getHeartbeatInterval() {
    return heartbeatInterval;
  }

  public void setHeartbeatInterval(Duration heartbeatInterval) {
    this.heartbeatInterval = heartbeatInterval;
  }

  public Duration getControlPlaneTimeout() {
    return controlPlaneTimeout;
  }

  public void setControlPlaneTimeout(Duration controlPlaneTimeout) {
    this.controlPlaneTimeout = controlPlaneTimeout;
  }

  public Duration getRegisterTimeout() {
    return registerTimeout;
  }

  public void setRegisterTimeout(Duration registerTimeout) {
    this.registerTimeout = registerTimeout;
  }

  public Duration getReconnectMinBackoff() {
    return reconnectMinBackoff;
  }

  public void setReconnectMinBackoff(Duration reconnectMinBackoff) {
    this.reconnectMinBackoff = reconnectMinBackoff;
  }

  public Duration getReconnectMaxBackoff() {
    return reconnectMaxBackoff;
  }

  public void setReconnectMaxBackoff(Duration reconnectMaxBackoff) {
    this.reconnectMaxBackoff = reconnectMaxBackoff;
  }

  public Duration getPingInterval() {
    return pingInterval;
  }

  public void setPingInterval(Duration pingInterval) {
    this.pingInterval = pingInterval;
  }

  public Duration getPongTimeout() {
    return pongTimeout;
  }

  public void setPongTimeout(Duration pongTimeout) {
    this.pongTimeout = pongTimeout;
  }

  public int getMaxConcurrentOps() {
    return maxConcurrentOps;
  }

  public void setMaxConcurrentOps(int maxConcurrentOps) {
    this.maxConcurrentOps = maxConcurrentOps;
  }

  public List<Instance> getInstances() {
    return instances;
  }

  public void setInstances(List<Instance> instances) {
    this.instances = instances;
  }
}
