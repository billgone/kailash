/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.engine.config.MetaTextEncryptionConverter;
import com.wxcount.kailash.engine.pool.model.PgPoolResourceState;
import com.wxcount.kailash.sdk.dto.ResourceConnection;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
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
    name = "ka_pg_pool_resource",
    uniqueConstraints = {
      @UniqueConstraint(
          name = "uk_ka_pg_pool_resource_schema",
          columnNames = {"instance_name", "schema_name"}),
      @UniqueConstraint(
          name = "uk_ka_pg_pool_resource_role",
          columnNames = {"instance_name", "role_name"}),
      @UniqueConstraint(
          name = "uk_ka_pg_pool_resource_next_schema",
          columnNames = {"instance_name", "next_schema_name"}),
      @UniqueConstraint(
          name = "uk_ka_pg_pool_resource_next_role",
          columnNames = {"instance_name", "next_role_name"})
    },
    indexes = {
      @Index(
          name = "idx_ka_pg_pool_resource_claim",
          columnList = "instance_name,schema_suffix,create_schema_privilege,state,id"),
      @Index(
          name = "idx_ka_pg_pool_resource_worker",
          columnList = "state,next_retry_at,attempt_started_at"),
      @Index(name = "idx_ka_pg_pool_resource_capacity", columnList = "instance_name,state")
    })
public class PgPoolResourceEntity {

  @Id
  @Column(nullable = false, length = 64)
  private String id;

  @Column(nullable = false, length = 64)
  private String instanceName;

  @Column(nullable = false, length = 64)
  private String schemaSuffix;

  @Column(nullable = false)
  private boolean createSchemaPrivilege;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 16)
  private PgPoolResourceState state;

  @Column(nullable = false)
  private long generation;

  @Column(length = 63)
  private String schemaName;

  @Column(length = 63)
  private String roleName;

  @Convert(converter = MetaTextEncryptionConverter.class)
  @Column(columnDefinition = "varchar(1536)")
  private String password;

  @Mutability(ImmutableResourceConnectionMutabilityPlan.class)
  @Convert(converter = ResourceConnectionJsonConverter.class)
  @Column(name = "connection_json", columnDefinition = "longtext")
  @JdbcTypeCode(SqlTypes.VARCHAR)
  private ResourceConnection connectionJson;

  @Column(length = 1024)
  private String prepareEndpoint;

  @Column(length = 1024)
  private String preparePoolEndpoint;

  @Column(length = 63)
  private String nextSchemaName;

  @Column(length = 63)
  private String nextRoleName;

  @Convert(converter = MetaTextEncryptionConverter.class)
  @Column(columnDefinition = "varchar(1536)")
  private String nextPassword;

  @Column(nullable = false)
  private int currentAttempt;

  @Column(nullable = false)
  private boolean disablePending;

  private Instant attemptStartedAt;

  private Instant nextRetryAt;

  @Column(nullable = false)
  private int consecutiveFailures;

  @Column(columnDefinition = "text")
  private String lastError;

  private Instant errorSince;

  @Column(nullable = false)
  private boolean unrecoverableNotified;

  private Instant releasedAt;

  private Instant discardedAt;

  private Instant cleanupConfirmedAt;

  private Instant lastUsedAt;

  @Column(nullable = false)
  private Instant createdAt;

  @Column(nullable = false)
  private Instant updatedAt;

  public PgPoolResourceEntity() {

  }

  public String getId() {
    return id;
  }

  public void setId(String id) {
    this.id = id;
  }

  public String getInstanceName() {
    return instanceName;
  }

  public void setInstanceName(String instanceName) {
    this.instanceName = instanceName;
  }

  public String getSchemaSuffix() {
    return schemaSuffix;
  }

  public void setSchemaSuffix(String schemaSuffix) {
    this.schemaSuffix = schemaSuffix;
  }

  public boolean isCreateSchemaPrivilege() {
    return createSchemaPrivilege;
  }

  public void setCreateSchemaPrivilege(Boolean createSchemaPrivilege) {
    this.createSchemaPrivilege = Boolean.TRUE.equals(createSchemaPrivilege);
  }

  public PgPoolResourceState getState() {
    return state;
  }

  public void setState(PgPoolResourceState state) {
    if (this.state != null
        && state != null
        && this.state != state
        && !this.state.canTransitionTo(state)) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "illegal PG pool resource transition: " + this.state + " -> " + state);
    }
    this.state = state;
  }

  public long getGeneration() {
    return generation;
  }

  public void setGeneration(long generation) {
    this.generation = generation;
  }

  public String getSchemaName() {
    return schemaName;
  }

  public void setSchemaName(String schemaName) {
    this.schemaName = schemaName;
  }

  public String getRoleName() {
    return roleName;
  }

  public void setRoleName(String roleName) {
    this.roleName = roleName;
  }

  public String getPassword() {
    return password;
  }

  public void setPassword(String password) {
    this.password = password;
  }

  public ResourceConnection getConnectionJson() {
    return connectionJson;
  }

  public void setConnectionJson(ResourceConnection connectionJson) {
    this.connectionJson = connectionJson;
  }

  public String getPrepareEndpoint() {
    return prepareEndpoint;
  }

  public void setPrepareEndpoint(String prepareEndpoint) {
    this.prepareEndpoint = prepareEndpoint;
  }

  public String getPreparePoolEndpoint() {
    return preparePoolEndpoint;
  }

  public void setPreparePoolEndpoint(String preparePoolEndpoint) {
    this.preparePoolEndpoint = preparePoolEndpoint;
  }

  public String getNextSchemaName() {
    return nextSchemaName;
  }

  public void setNextSchemaName(String nextSchemaName) {
    this.nextSchemaName = nextSchemaName;
  }

  public String getNextRoleName() {
    return nextRoleName;
  }

  public void setNextRoleName(String nextRoleName) {
    this.nextRoleName = nextRoleName;
  }

  public String getNextPassword() {
    return nextPassword;
  }

  public void setNextPassword(String nextPassword) {
    this.nextPassword = nextPassword;
  }

  public int getCurrentAttempt() {
    return currentAttempt;
  }

  public void setCurrentAttempt(int currentAttempt) {
    this.currentAttempt = currentAttempt;
  }

  public boolean isDisablePending() {
    return disablePending;
  }

  public void setDisablePending(boolean disablePending) {
    this.disablePending = disablePending;
  }

  public Instant getAttemptStartedAt() {
    return attemptStartedAt;
  }

  public void setAttemptStartedAt(Instant attemptStartedAt) {
    this.attemptStartedAt = attemptStartedAt;
  }

  public Instant getNextRetryAt() {
    return nextRetryAt;
  }

  public void setNextRetryAt(Instant nextRetryAt) {
    this.nextRetryAt = nextRetryAt;
  }

  public int getConsecutiveFailures() {
    return consecutiveFailures;
  }

  public void setConsecutiveFailures(int consecutiveFailures) {
    this.consecutiveFailures = consecutiveFailures;
  }

  public String getLastError() {
    return lastError;
  }

  public void setLastError(String lastError) {
    this.lastError = lastError;
  }

  public Instant getErrorSince() {
    return errorSince;
  }

  public void setErrorSince(Instant errorSince) {
    this.errorSince = errorSince;
  }

  public boolean isUnrecoverableNotified() {
    return unrecoverableNotified;
  }

  public void setUnrecoverableNotified(boolean unrecoverableNotified) {
    this.unrecoverableNotified = unrecoverableNotified;
  }

  public Instant getReleasedAt() {
    return releasedAt;
  }

  public void setReleasedAt(Instant releasedAt) {
    this.releasedAt = releasedAt;
  }

  public Instant getDiscardedAt() {
    return discardedAt;
  }

  public void setDiscardedAt(Instant discardedAt) {
    this.discardedAt = discardedAt;
  }

  public Instant getCleanupConfirmedAt() {
    return cleanupConfirmedAt;
  }

  public void setCleanupConfirmedAt(Instant cleanupConfirmedAt) {
    this.cleanupConfirmedAt = cleanupConfirmedAt;
  }

  public Instant getLastUsedAt() {
    return lastUsedAt;
  }

  public void setLastUsedAt(Instant lastUsedAt) {
    this.lastUsedAt = lastUsedAt;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public void setCreatedAt(Instant createdAt) {
    this.createdAt = createdAt;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }

  public void setUpdatedAt(Instant updatedAt) {
    this.updatedAt = updatedAt;
  }
}
