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
import java.time.Instant;

@SuppressWarnings({"PMD.UnnecessaryConstructor", "PMD.UncommentedEmptyConstructor"})
@Entity
@Table(
    name = "ka_slot_stats_sample",
    indexes = {
      @Index(name = "idx_ka_stats_sample_slot_time", columnList = "slot_id, sampled_at"),
      @Index(name = "idx_ka_stats_sample_time", columnList = "sampled_at"),
      @Index(name = "idx_ka_stats_sample_owner_time", columnList = "owner, sampled_at")
    })
public class SlotStatsSampleEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(columnDefinition = "integer")
  private Long id;

  @Column(nullable = false, length = 64)
  private String slotId;

  @Column(length = 64)
  private String category;

  @Column(length = 64)
  private String owner;

  @Column(length = 64)
  private String tenantId;

  @Column(length = 64)
  private String agentId;

  @Column(nullable = false)
  private Instant sampledAt;

  @Column private Long docCount;

  @Column(length = 64)
  private String sizeBytes;

  @Column(columnDefinition = "text")
  private String extraJson;

  public SlotStatsSampleEntity() {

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

  public String getOwner() {
    return owner;
  }

  public void setOwner(String owner) {
    this.owner = owner;
  }

  public String getTenantId() {
    return tenantId;
  }

  public void setTenantId(String tenantId) {
    this.tenantId = tenantId;
  }

  public String getAgentId() {
    return agentId;
  }

  public void setAgentId(String agentId) {
    this.agentId = agentId;
  }

  public Instant getSampledAt() {
    return sampledAt;
  }

  public void setSampledAt(Instant sampledAt) {
    this.sampledAt = sampledAt;
  }

  public Long getDocCount() {
    return docCount;
  }

  public void setDocCount(Long docCount) {
    this.docCount = docCount;
  }

  public String getSizeBytes() {
    return sizeBytes;
  }

  public void setSizeBytes(String sizeBytes) {
    this.sizeBytes = sizeBytes;
  }

  public String getExtraJson() {
    return extraJson;
  }

  public void setExtraJson(String extraJson) {
    this.extraJson = extraJson;
  }
}
