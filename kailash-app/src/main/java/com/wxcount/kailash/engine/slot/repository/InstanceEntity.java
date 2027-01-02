/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.engine.config.KailashMetaJson;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Converter;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;

@SuppressWarnings({
  "PMD.UnnecessaryConstructor",
  "PMD.UncommentedEmptyConstructor",
  "PMD.TooManyFields",
  "PMD.ExcessivePublicCount"
})
@Entity
@Table(
    name = "ka_instance",
    uniqueConstraints =
        @UniqueConstraint(
            name = "uk_ka_instance_category_name",
            columnNames = {"category", "name"}))
public class InstanceEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(columnDefinition = "integer")
  private Long id;

  @Column(nullable = false, length = 64)
  private String category;

  @Column(nullable = false, length = 64)
  private String name;

  @Column(nullable = false, length = 64)
  private String agentId;

  @Column(length = 32)
  private String version;

  @Column(nullable = false, length = 1024)
  private String endpoint;

  @Column(length = 1024)
  private String managementUrl;

  private String adminUsername;
  private String adminPassword;
  private String adminToken;

  @Convert(converter = AttributesConverter.class)
  private Map<String, String> attributes;

  @Column(name = "gauges_json")
  @Convert(converter = GaugesConverter.class)
  private Map<String, Long> gauges;

  @Column(nullable = false)
  private Instant registeredAt;

  @Column(nullable = false)
  private Integer capacity;

  @Column(nullable = false)
  private boolean healthy = true;

  private Instant lastProbeAt;

  @Column(length = 256)
  private String lastProbeDetail;

  @Column(nullable = false)
  private int probeFailures;

  private Instant downSince;

  @Column(length = 64)
  private String tenantId;

  @Column(length = 64)
  private String site;

  @Convert(converter = StringListConverter.class)
  private List<String> supportedVersions;

  @Convert(converter = StringListConverter.class)
  private List<String> capabilities;

  private Integer poolCapacity;

  @Column(columnDefinition = "TEXT")
  private String poolWarmup;

  @Column(columnDefinition = "TEXT")
  private String poolEndpoint;

  private Integer pgPoolSize;

  private Integer pgWorkerPoolSize;

  private Boolean poolPrewarmCompleted = false;

  public InstanceEntity() {

  }

  public Long getId() {
    return id;
  }

  public void setId(Long id) {
    this.id = id;
  }

  public String getCategory() {
    return category;
  }

  public void setCategory(String category) {
    this.category = category;
  }

  public String getName() {
    return name;
  }

  public void setName(String name) {
    this.name = name;
  }

  public String getAgentId() {
    return agentId;
  }

  public void setAgentId(String agentId) {
    this.agentId = agentId;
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

  public SlotCredentials getAdminCredentials() {
    if (adminUsername == null && adminPassword == null && adminToken == null) {
      return null;
    }
    return new SlotCredentials(adminUsername, adminPassword, adminToken);
  }

  @SuppressWarnings("PMD.NullAssignment")
  public void setAdminCredentials(SlotCredentials credentials) {
    this.adminUsername = credentials == null ? null : credentials.username();
    this.adminPassword = credentials == null ? null : credentials.password();
    this.adminToken = credentials == null ? null : credentials.token();
  }

  public Map<String, String> getAttributes() {
    return attributes;
  }

  public void setAttributes(Map<String, String> attributes) {
    this.attributes = attributes;
  }

  public Map<String, Long> getGauges() {
    return gauges;
  }

  public void setGauges(Map<String, Long> gauges) {
    this.gauges = gauges;
  }

  public Instant getRegisteredAt() {
    return registeredAt;
  }

  public void setRegisteredAt(Instant registeredAt) {
    this.registeredAt = registeredAt;
  }

  public Integer getCapacity() {
    return capacity;
  }

  public void setCapacity(Integer capacity) {
    this.capacity = capacity;
  }

  public boolean isHealthy() {
    return healthy;
  }

  public void setHealthy(boolean healthy) {
    this.healthy = healthy;
  }

  public Instant getLastProbeAt() {
    return lastProbeAt;
  }

  public void setLastProbeAt(Instant lastProbeAt) {
    this.lastProbeAt = lastProbeAt;
  }

  public String getLastProbeDetail() {
    return lastProbeDetail;
  }

  public void setLastProbeDetail(String lastProbeDetail) {
    this.lastProbeDetail = lastProbeDetail;
  }

  public int getProbeFailures() {
    return probeFailures;
  }

  public void setProbeFailures(int probeFailures) {
    this.probeFailures = probeFailures;
  }

  public Instant getDownSince() {
    return downSince;
  }

  @SuppressWarnings("PMD.NullAssignment")
  public void setDownSince(Instant downSince) {
    this.downSince = downSince;
  }

  public String getTenantId() {
    return tenantId;
  }

  public void setTenantId(String tenantId) {
    this.tenantId = tenantId;
  }

  public String getSite() {
    return site;
  }

  public void setSite(String site) {
    this.site = site;
  }

  public List<String> getSupportedVersions() {
    return supportedVersions;
  }

  public void setSupportedVersions(List<String> supportedVersions) {
    this.supportedVersions = supportedVersions;
  }

  public List<String> getCapabilities() {
    return capabilities;
  }

  public void setCapabilities(List<String> capabilities) {
    this.capabilities = capabilities;
  }

  public Integer getPoolCapacity() {
    return poolCapacity;
  }

  public void setPoolCapacity(Integer poolCapacity) {
    this.poolCapacity = poolCapacity;
  }

  public String getPoolWarmup() {
    return poolWarmup;
  }

  public void setPoolWarmup(String poolWarmup) {
    this.poolWarmup = poolWarmup;
  }

  public String getPoolEndpoint() {
    return poolEndpoint;
  }

  public void setPoolEndpoint(String poolEndpoint) {
    this.poolEndpoint = poolEndpoint;
  }

  public Integer getPgPoolSize() {
    return pgPoolSize;
  }

  public void setPgPoolSize(Integer pgPoolSize) {
    this.pgPoolSize = pgPoolSize;
  }

  public Integer getPgWorkerPoolSize() {
    return pgWorkerPoolSize;
  }

  public void setPgWorkerPoolSize(Integer pgWorkerPoolSize) {
    this.pgWorkerPoolSize = pgWorkerPoolSize;
  }

  public Boolean isPoolPrewarmCompleted() {
    return poolPrewarmCompleted;
  }

  public void setPoolPrewarmCompleted(Boolean poolPrewarmCompleted) {
    this.poolPrewarmCompleted = poolPrewarmCompleted;
  }

  @Converter
  static class AttributesConverter implements AttributeConverter<Map<String, String>, String> {

    private static final TypeReference<Map<String, String>> MAP_TYPE = new TypeReference<>() {};

    @Override
    public String convertToDatabaseColumn(Map<String, String> attributes) {
      return attributes == null ? null : KailashMetaJson.mapper().writeValueAsString(attributes);
    }

    @Override

    @SuppressWarnings("PMD.ReturnEmptyCollectionRatherThanNull")
    public Map<String, String> convertToEntityAttribute(String json) {
      if (json == null) {
        return null;
      }
      try {
        return KailashMetaJson.mapper().readValue(json, MAP_TYPE);
      } catch (JacksonException e) {

        throw new InternalErrorException(
            SystemErrorCode.JSON_PARSE_ERROR, "corrupt attributes json in ka_instance: " + json, e);
      }
    }
  }

  @Converter
  static class GaugesConverter implements AttributeConverter<Map<String, Long>, String> {

    private static final TypeReference<Map<String, Long>> MAP_TYPE = new TypeReference<>() {};

    @Override
    public String convertToDatabaseColumn(Map<String, Long> gauges) {
      return gauges == null ? null : KailashMetaJson.mapper().writeValueAsString(gauges);
    }

    @Override

    @SuppressWarnings("PMD.ReturnEmptyCollectionRatherThanNull")
    public Map<String, Long> convertToEntityAttribute(String json) {
      if (json == null) {
        return null;
      }
      try {
        return KailashMetaJson.mapper().readValue(json, MAP_TYPE);
      } catch (JacksonException e) {
        throw new InternalErrorException(
            SystemErrorCode.JSON_PARSE_ERROR, "corrupt gauges json in ka_instance: " + json, e);
      }
    }
  }

  @Converter
  static class StringListConverter implements AttributeConverter<List<String>, String> {

    private static final TypeReference<List<String>> LIST_TYPE = new TypeReference<>() {};

    @Override
    public String convertToDatabaseColumn(List<String> supportedVersions) {
      return supportedVersions == null
          ? null
          : KailashMetaJson.mapper().writeValueAsString(supportedVersions);
    }

    @Override

    @SuppressWarnings("PMD.ReturnEmptyCollectionRatherThanNull")
    public List<String> convertToEntityAttribute(String json) {
      if (json == null) {
        return null;
      }
      try {
        return KailashMetaJson.mapper().readValue(json, LIST_TYPE);
      } catch (JacksonException e) {

        throw new InternalErrorException(
            SystemErrorCode.JSON_PARSE_ERROR,
            "corrupt string-list json in ka_instance: " + json,
            e);
      }
    }
  }
}
