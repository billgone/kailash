/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.repository;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.wxcount.kailash.sdk.auth.UserRole;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;

@SuppressWarnings({"PMD.UnnecessaryConstructor", "PMD.UncommentedEmptyConstructor"})
@Entity
@Table(
    name = "ka_user",
    uniqueConstraints = {
      @UniqueConstraint(name = "uk_ka_user_username", columnNames = "username"),
      @UniqueConstraint(name = "uk_ka_user_nick_name", columnNames = "nick_name")
    })
public class UserEntity {

  @Id
  @Column(length = 21)
  private String id;

  @Column(nullable = false, length = 64)
  private String username;

  @Column(name = "nick_name", nullable = false, length = 64)
  private String nickName;

  @Column(name = "password_hash", nullable = false, length = 100)

  @JsonIgnore
  private String passwordHash;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 16)
  private UserRole role;

  @Column(name = "tenant_id", length = 64)
  private String tenantId;

  @Column(name = "agent_pool", length = 16)
  private String agentPool;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  public UserEntity() {

  }

  public String getId() {
    return id;
  }

  public void setId(String id) {
    this.id = id;
  }

  public String getUsername() {
    return username;
  }

  public void setUsername(String username) {
    this.username = username;
  }

  public String getNickName() {
    return nickName;
  }

  public void setNickName(String nickName) {
    this.nickName = nickName;
  }

  public String getPasswordHash() {
    return passwordHash;
  }

  public void setPasswordHash(String passwordHash) {
    this.passwordHash = passwordHash;
  }

  public UserRole getRole() {
    return role;
  }

  public void setRole(UserRole role) {
    this.role = role;
  }

  public String getTenantId() {
    return tenantId;
  }

  public void setTenantId(String tenantId) {
    this.tenantId = tenantId;
  }

  public String getAgentPool() {
    return agentPool;
  }

  public void setAgentPool(String agentPool) {
    this.agentPool = agentPool;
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
