/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import com.wxcount.kailash.engine.config.MetaTextEncryptionConverter;
import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.Mutability;
import org.hibernate.type.SqlTypes;

@SuppressWarnings({
  "PMD.UnnecessaryConstructor",
  "PMD.UncommentedEmptyConstructor",
  "PMD.TooManyFields",
  "PMD.ExcessivePublicCount"
})
@Entity
@Table(
    name = "ka_slot",
    uniqueConstraints = {
      @UniqueConstraint(name = "uk_ka_slot_slot_id", columnNames = "slot_id"),
      @UniqueConstraint(
          name = "uk_ka_slot_idempotency_key",
          columnNames = {"owner", "category", "idempotency_key"})
    },
    indexes = {
      @Index(name = "idx_ka_slot_category", columnList = "category"),
      @Index(name = "idx_ka_slot_expires_at", columnList = "expires_at"),
      @Index(name = "idx_ka_slot_credential_group_id", columnList = "credential_group_id")
    })
public class SlotEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(columnDefinition = "integer")
  private Long id;

  @Column(nullable = false)
  private String slotId;

  @Column(nullable = false)
  private String category;

  @Column(nullable = false, length = 64)
  private String callerApp;

  @Column(nullable = false, length = 64)
  private String callerRun;

  @Column(nullable = false)
  private String resourceName;

  @Column(nullable = false)
  private long resourceGeneration;

  @Column(length = 64)
  private String poolResourceId;

  @Column private Long poolResourceGeneration;

  @Column(length = 1024)
  private String poolPrepareEndpoint;

  @Column(length = 1024)
  private String poolPreparePoolEndpoint;

  @Deprecated @Column private String endpoint;

  @Mutability(ImmutableResourceConnectionMutabilityPlan.class)
  @Convert(converter = ResourceConnectionJsonConverter.class)
  @Column(name = "connection_json")
  private ResourceConnection connection;

  private String credentialsUsername;

  @Convert(converter = MetaTextEncryptionConverter.class)
  @Column(columnDefinition = "varchar(1536)")
  private String credentialsPassword;

  @Convert(converter = MetaTextEncryptionConverter.class)
  @Column(columnDefinition = "varchar(6144)")
  private String credentialsToken;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private SlotStatus status;

  @Column(length = 21)
  private String owner;

  @Column(nullable = false)
  private Instant createdAt;

  @Column(nullable = false)
  private Instant expiresAt;

  @Mutability(ImmutableSlotSpecMutabilityPlan.class)
  @Convert(converter = SlotSpecJsonConverter.class)
  @Column(columnDefinition = "longtext")
  @JdbcTypeCode(SqlTypes.VARCHAR)
  private SlotSpec spec;

  private String managementUrl;

  private String channelPrefix;

  private String instanceName;

  @Column(nullable = false)
  private Instant stateChangedAt;

  @Enumerated(EnumType.STRING)
  @Column(length = 16)
  private SlotStatus prevStatus;

  @Column(length = 64)
  private String tenantId;

  @Column(length = 64)
  private String site;

  @Column(nullable = false)
  private boolean provider;

  @Column(length = 128)
  private String idempotencyKey;

  @Column(length = 64)
  private String boundSnapshotId;

  @Column(nullable = true)
  private Long credentialGroupId;

  @Column(nullable = true)
  private Instant credentialGroupLeftAt;

  public SlotEntity() {

  }

  public Long getId() {
    return id;
  }

  public void setId(Long id) {
    this.id = id;
  }

  public String getSlotId() {
    return slotId;
  }

  public void setSlotId(String slotId) {
    this.slotId = slotId;
  }

  public String getCategory() {
    return category;
  }

  public void setCategory(String category) {
    this.category = category;
  }

  public String getCallerApp() {
    return callerApp;
  }

  public void setCallerApp(String callerApp) {
    this.callerApp = callerApp;
  }

  public String getCallerRun() {
    return callerRun;
  }

  public void setCallerRun(String callerRun) {
    this.callerRun = callerRun;
  }

  public String getResourceName() {
    return resourceName;
  }

  public void setResourceName(String resourceName) {
    this.resourceName = resourceName;
  }

  public long getResourceGeneration() {
    return resourceGeneration;
  }

  public void setResourceGeneration(long resourceGeneration) {
    this.resourceGeneration = resourceGeneration;
  }

  public String getPoolResourceId() {
    return poolResourceId;
  }

  public void setPoolResourceId(String poolResourceId) {
    this.poolResourceId = poolResourceId;
  }

  public Long getPoolResourceGeneration() {
    return poolResourceGeneration;
  }

  public void setPoolResourceGeneration(Long poolResourceGeneration) {
    this.poolResourceGeneration = poolResourceGeneration;
  }

  public String getPoolPrepareEndpoint() {
    return poolPrepareEndpoint;
  }

  public void setPoolPrepareEndpoint(String poolPrepareEndpoint) {
    this.poolPrepareEndpoint = poolPrepareEndpoint;
  }

  public String getPoolPreparePoolEndpoint() {
    return poolPreparePoolEndpoint;
  }

  public void setPoolPreparePoolEndpoint(String poolPreparePoolEndpoint) {
    this.poolPreparePoolEndpoint = poolPreparePoolEndpoint;
  }

  @Deprecated
  public String getEndpoint() {
    return endpoint;
  }

  @Deprecated
  public void setEndpoint(String endpoint) {
    this.endpoint = endpoint;
  }

  public ResourceConnection getConnection() {
    return connection;
  }

  public void setConnection(ResourceConnection connection) {
    this.connection = connection;
  }

  public SlotCredentials getCredentials() {
    if (credentialsUsername == null && credentialsPassword == null && credentialsToken == null) {
      return null;
    }
    return new SlotCredentials(credentialsUsername, credentialsPassword, credentialsToken);
  }

  @SuppressWarnings("PMD.NullAssignment")
  public void setCredentials(SlotCredentials credentials) {
    this.credentialsUsername = credentials == null ? null : credentials.username();
    this.credentialsPassword = credentials == null ? null : credentials.password();
    this.credentialsToken = credentials == null ? null : credentials.token();
  }

  public SlotStatus getStatus() {
    return status;
  }

  public void setStatus(SlotStatus status) {
    this.status = status;
  }

  public String getOwner() {
    return owner;
  }

  public void setOwner(String owner) {
    this.owner = owner;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public void setCreatedAt(Instant createdAt) {
    this.createdAt = createdAt;
  }

  public Instant getExpiresAt() {
    return expiresAt;
  }

  public void setExpiresAt(Instant expiresAt) {
    this.expiresAt = expiresAt;
  }

  public SlotSpec getSpec() {
    return spec;
  }

  public void setSpec(SlotSpec spec) {
    this.spec = spec;
  }

  @Deprecated
  public String getManagementUrl() {
    return managementUrl;
  }

  @Deprecated
  public void setManagementUrl(String managementUrl) {
    this.managementUrl = managementUrl;
  }

  @Deprecated
  public String getChannelPrefix() {
    return channelPrefix;
  }

  @Deprecated
  public void setChannelPrefix(String channelPrefix) {
    this.channelPrefix = channelPrefix;
  }

  public String getInstanceName() {
    return instanceName;
  }

  public void setInstanceName(String instanceName) {
    this.instanceName = instanceName;
  }

  public Instant getStateChangedAt() {
    return stateChangedAt;
  }

  public void setStateChangedAt(Instant stateChangedAt) {
    this.stateChangedAt = stateChangedAt;
  }

  public SlotStatus getPrevStatus() {
    return prevStatus;
  }

  public void setPrevStatus(SlotStatus prevStatus) {
    this.prevStatus = prevStatus;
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

  public boolean isProvider() {
    return provider;
  }

  public void setProvider(boolean provider) {
    this.provider = provider;
  }

  public String getIdempotencyKey() {
    return idempotencyKey;
  }

  public void setIdempotencyKey(String idempotencyKey) {
    this.idempotencyKey = idempotencyKey;
  }

  public Long getCredentialGroupId() {
    return credentialGroupId;
  }

  public void setCredentialGroupId(Long credentialGroupId) {
    this.credentialGroupId = credentialGroupId;
  }

  public Instant getCredentialGroupLeftAt() {
    return credentialGroupLeftAt;
  }

  public void setCredentialGroupLeftAt(Instant credentialGroupLeftAt) {
    this.credentialGroupLeftAt = credentialGroupLeftAt;
  }

  public String getBoundSnapshotId() {
    return boundSnapshotId;
  }

  public void setBoundSnapshotId(String boundSnapshotId) {
    this.boundSnapshotId = boundSnapshotId;
  }
}
