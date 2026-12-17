/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.tenant.repository;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import java.time.Instant;

@SuppressWarnings({"PMD.UnnecessaryConstructor", "PMD.UncommentedEmptyConstructor"})
@Entity
@Table(name = "ka_tenant")
public class TenantEntity {

  @Id
  @Column(length = 64)
  private String tenantId;

  @Lob
  @Column(columnDefinition = "text")
  private String sitePriority;

  @Column(nullable = false)
  private boolean providerFallback;

  @Column private Integer providerSlotQuota;

  @Column(nullable = false)
  private Instant createdAt;

  @Column(nullable = false)
  private Instant updatedAt;

  public TenantEntity() {

  }

  public String getTenantId() {
    return tenantId;
  }

  public void setTenantId(String tenantId) {
    this.tenantId = tenantId;
  }

  public String getSitePriority() {
    return sitePriority;
  }

  public void setSitePriority(String sitePriority) {
    this.sitePriority = sitePriority;
  }

  public boolean isProviderFallback() {
    return providerFallback;
  }

  public void setProviderFallback(boolean providerFallback) {
    this.providerFallback = providerFallback;
  }

  public Integer getProviderSlotQuota() {
    return providerSlotQuota;
  }

  public void setProviderSlotQuota(Integer providerSlotQuota) {
    this.providerSlotQuota = providerSlotQuota;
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
