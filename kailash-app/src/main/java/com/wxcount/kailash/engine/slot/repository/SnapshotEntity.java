/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;

@SuppressWarnings({"PMD.UnnecessaryConstructor", "PMD.UncommentedEmptyConstructor"})
@Entity
@Table(
    name = "ka_snapshot",
    uniqueConstraints =
        @UniqueConstraint(name = "uk_ka_snapshot_snapshot_id", columnNames = "snapshot_id"),
    indexes = {
      @Index(name = "idx_ka_snapshot_slot_id", columnList = "slot_id"),
      @Index(name = "idx_ka_snapshot_owner", columnList = "owner")
    })
public class SnapshotEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(columnDefinition = "integer")
  private Long id;

  @Column(nullable = false)
  private String snapshotId;

  @Column(nullable = false)
  private String slotId;

  @Column private String snapshotRef;

  @Column private String owner;

  @Column private String category;

  @Column private Long sizeBytes;

  @Column(nullable = false)
  private boolean autoDeleteOnRelease;

  @Column private String sourceInstanceName;

  @Column(length = 64)
  private String agentId;

  @Column(length = 64)
  private String tenantId;

  @Column(nullable = false)
  private Instant createdAt;

  public SnapshotEntity() {

  }

  public Long getId() {
    return id;
  }

  public void setId(Long id) {
    this.id = id;
  }

  public String getSnapshotId() {
    return snapshotId;
  }

  public void setSnapshotId(String snapshotId) {
    this.snapshotId = snapshotId;
  }

  public String getSlotId() {
    return slotId;
  }

  public void setSlotId(String slotId) {
    this.slotId = slotId;
  }

  public String getSnapshotRef() {
    return snapshotRef;
  }

  public void setSnapshotRef(String snapshotRef) {
    this.snapshotRef = snapshotRef;
  }

  public String getOwner() {
    return owner;
  }

  public void setOwner(String owner) {
    this.owner = owner;
  }

  public String getCategory() {
    return category;
  }

  public void setCategory(String category) {
    this.category = category;
  }

  public Long getSizeBytes() {
    return sizeBytes;
  }

  public void setSizeBytes(Long sizeBytes) {
    this.sizeBytes = sizeBytes;
  }

  public boolean isAutoDeleteOnRelease() {
    return autoDeleteOnRelease;
  }

  public void setAutoDeleteOnRelease(boolean autoDeleteOnRelease) {
    this.autoDeleteOnRelease = autoDeleteOnRelease;
  }

  public String getSourceInstanceName() {
    return sourceInstanceName;
  }

  public void setSourceInstanceName(String sourceInstanceName) {
    this.sourceInstanceName = sourceInstanceName;
  }

  public String getAgentId() {
    return agentId;
  }

  public void setAgentId(String agentId) {
    this.agentId = agentId;
  }

  public String getTenantId() {
    return tenantId;
  }

  public void setTenantId(String tenantId) {
    this.tenantId = tenantId;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public void setCreatedAt(Instant createdAt) {
    this.createdAt = createdAt;
  }
}
