/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.repository;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@SuppressWarnings({"PMD.UnnecessaryConstructor", "PMD.UncommentedEmptyConstructor"})
@Entity
@Table(name = "ka_agent")
public class AgentEntity {

  public static final String POOL_TENANT = "TENANT";

  public static final double DEFAULT_WEIGHT = 1.0;

  @Id
  @Column(length = 64)
  private String agentId;

  @Column(nullable = false)
  private Instant lastHeartbeatAt;

  @Column(nullable = false)
  private Instant registeredAt;

  @Column(length = 64)
  private String tenantId;

  @Column(length = 64)
  private String site;

  @Column(nullable = false, length = 16)
  private String pool = POOL_TENANT;

  @Column(nullable = false)
  private double weight = DEFAULT_WEIGHT;

  @Column private Boolean poolEmptyEnabled;

  @Column private Boolean poolInitializedEnabled;

  public Boolean isPoolEmptyEnabled() {
    return poolEmptyEnabled;
  }

  public void setPoolEmptyEnabled(Boolean poolEmptyEnabled) {
    this.poolEmptyEnabled = poolEmptyEnabled;
  }

  public Boolean isPoolInitializedEnabled() {
    return poolInitializedEnabled;
  }

  public void setPoolInitializedEnabled(Boolean poolInitializedEnabled) {
    this.poolInitializedEnabled = poolInitializedEnabled;
  }

  public AgentEntity() {

  }

  public String getAgentId() {
    return agentId;
  }

  public void setAgentId(String agentId) {
    this.agentId = agentId;
  }

  public Instant getLastHeartbeatAt() {
    return lastHeartbeatAt;
  }

  public void setLastHeartbeatAt(Instant lastHeartbeatAt) {
    this.lastHeartbeatAt = lastHeartbeatAt;
  }

  public Instant getRegisteredAt() {
    return registeredAt;
  }

  public void setRegisteredAt(Instant registeredAt) {
    this.registeredAt = registeredAt;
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

  public String getPool() {
    return pool;
  }

  public void setPool(String pool) {
    this.pool = pool;
  }

  public double getWeight() {
    return weight;
  }

  public void setWeight(double weight) {
    this.weight = weight;
  }
}
