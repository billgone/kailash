/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.repository;

import com.wxcount.kailash.engine.config.MetaTextEncryptionConverter;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@SuppressWarnings({"PMD.UnnecessaryConstructor", "PMD.UncommentedEmptyConstructor"})
@Entity
@Table(
    name = "ka_operation",
    indexes = {
      @Index(name = "idx_ka_operation_agent_status", columnList = "agent_id, status, created_at"),
      @Index(name = "idx_ka_operation_slot", columnList = "slot_id")
    })
public class OperationEntity {

  @Id
  @Column(length = 32)
  private String id;

  @Column(nullable = false, length = 32)
  private String slotId;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 16)
  private OperationType op;

  @Column(nullable = false, length = 64)
  private String agentId;

  @Column(nullable = false, length = 64)
  private String instanceName;

  @Convert(converter = MetaTextEncryptionConverter.class)
  @Column(nullable = false, columnDefinition = "longtext")
  @JdbcTypeCode(SqlTypes.VARCHAR)
  private String payload;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 16)
  private OperationStatus status;

  @Convert(converter = MetaTextEncryptionConverter.class)
  @Column(columnDefinition = "longtext")
  @JdbcTypeCode(SqlTypes.VARCHAR)
  private String result;

  @Column(nullable = false)
  private Instant createdAt;

  private Instant finishedAt;

  public OperationEntity() {

  }

  public String getId() {
    return id;
  }

  public void setId(String id) {
    this.id = id;
  }

  public String getSlotId() {
    return slotId;
  }

  public void setSlotId(String slotId) {
    this.slotId = slotId;
  }

  public OperationType getOp() {
    return op;
  }

  public void setOp(OperationType op) {
    this.op = op;
  }

  public String getAgentId() {
    return agentId;
  }

  public void setAgentId(String agentId) {
    this.agentId = agentId;
  }

  public String getInstanceName() {
    return instanceName;
  }

  public void setInstanceName(String instanceName) {
    this.instanceName = instanceName;
  }

  public String getPayload() {
    return payload;
  }

  public void setPayload(String payload) {
    this.payload = payload;
  }

  public OperationStatus getStatus() {
    return status;
  }

  public void setStatus(OperationStatus status) {
    this.status = status;
  }

  public String getResult() {
    return result;
  }

  public void setResult(String result) {
    this.result = result;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public void setCreatedAt(Instant createdAt) {
    this.createdAt = createdAt;
  }

  public Instant getFinishedAt() {
    return finishedAt;
  }

  public void setFinishedAt(Instant finishedAt) {
    this.finishedAt = finishedAt;
  }

  public enum OperationType {

    ACQUIRE,

    PROVISION,

    DEPROVISION,

    SNAPSHOT,

    RESTORE,

    PROBE_HEALTH,

    PROBE_LOGS,

    PROBE_STATS,

    RECONCILE
  }

  public enum OperationStatus {

    SENT,

    DISCONNECTED,

    SUCCEEDED,

    FAILED,

    CANCELLED
  }
}
