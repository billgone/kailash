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
    name = "ka_slot_stats_hourly",
    indexes = {
      @Index(name = "idx_ka_stats_hourly_owner_hour", columnList = "owner, hour_bucket"),
      @Index(name = "idx_ka_stats_hourly_hour", columnList = "hour_bucket")
    })
public class SlotStatsHourlyEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(columnDefinition = "integer")
  private Long id;

  @Column(nullable = false)
  private Instant hourBucket;

  @Column(length = 64)
  private String owner;

  @Column(length = 64)
  private String tenantId;

  @Column(length = 64)
  private String agentId;

  @Column(length = 64)
  private String category;

  @Column private Long slotCount;

  @Column private Long sampleCount;

  @Column private Long docCountLastSum;

  @Column private Long docCountMax;

  public SlotStatsHourlyEntity() {

  }

  public Long getId() {
    return id;
  }

  public void setId(Long id) {
    this.id = id;
  }

  public Instant getHourBucket() {
    return hourBucket;
  }

  public void setHourBucket(Instant hourBucket) {
    this.hourBucket = hourBucket;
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

  public String getCategory() {
    return category;
  }

  public void setCategory(String category) {
    this.category = category;
  }

  public Long getSlotCount() {
    return slotCount;
  }

  public void setSlotCount(Long slotCount) {
    this.slotCount = slotCount;
  }

  public Long getSampleCount() {
    return sampleCount;
  }

  public void setSampleCount(Long sampleCount) {
    this.sampleCount = sampleCount;
  }

  public Long getDocCountLastSum() {
    return docCountLastSum;
  }

  public void setDocCountLastSum(Long docCountLastSum) {
    this.docCountLastSum = docCountLastSum;
  }

  public Long getDocCountMax() {
    return docCountMax;
  }

  public void setDocCountMax(Long docCountMax) {
    this.docCountMax = docCountMax;
  }
}
