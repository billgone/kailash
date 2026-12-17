/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.placement.repository;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;

@SuppressWarnings({"PMD.UnnecessaryConstructor", "PMD.UncommentedEmptyConstructor"})
@Entity
@Table(
    name = "ka_affinity",
    indexes = @Index(name = "idx_ka_affinity_expiry", columnList = "updated_at"))
@IdClass(AffinityEntity.AffinityId.class)
public class AffinityEntity {

  @Id
  @Column(length = 64)
  private String tenantId;

  @Id
  @Column(length = 128)
  private String clientId;

  @Id
  @Column(length = 64)
  private String category;

  @Column(nullable = false, length = 64)
  private String agentId;

  @Column(nullable = false, length = 64)
  private String instanceName;

  @Column(length = 64)
  private String site;

  @Column(nullable = false)
  private Instant updatedAt;

  public AffinityEntity() {

  }

  public String getTenantId() {
    return tenantId;
  }

  public void setTenantId(String tenantId) {
    this.tenantId = tenantId;
  }

  public String getClientId() {
    return clientId;
  }

  public void setClientId(String clientId) {
    this.clientId = clientId;
  }

  public String getCategory() {
    return category;
  }

  public void setCategory(String category) {
    this.category = category;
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

  public String getSite() {
    return site;
  }

  public void setSite(String site) {
    this.site = site;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }

  public void setUpdatedAt(Instant updatedAt) {
    this.updatedAt = updatedAt;
  }

  public static class AffinityId implements Serializable {

    private static final long serialVersionUID = 1L;

    private String tenantId;
    private String clientId;
    private String category;

    public AffinityId() {

    }

    public AffinityId(String tenantId, String clientId, String category) {
      this.tenantId = tenantId;
      this.clientId = clientId;
      this.category = category;
    }

    @Override
    public boolean equals(Object o) {
      if (this == o) {
        return true;
      }
      if (!(o instanceof AffinityId that)) {
        return false;
      }
      return Objects.equals(tenantId, that.tenantId)
          && Objects.equals(clientId, that.clientId)
          && Objects.equals(category, that.category);
    }

    @Override
    public int hashCode() {
      return Objects.hash(tenantId, clientId, category);
    }
  }
}
