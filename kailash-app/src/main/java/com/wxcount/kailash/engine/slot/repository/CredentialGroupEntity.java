/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import com.wxcount.kailash.engine.config.MetaTextEncryptionConverter;
import com.wxcount.kailash.sdk.slot.CredentialGroupState;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

@SuppressWarnings({"PMD.UnnecessaryConstructor", "PMD.UncommentedEmptyConstructor"})
@Entity
@Table(
    name = "ka_credential_group",
    uniqueConstraints =
        @UniqueConstraint(
            name = "uk_ka_credential_group_cat_inst_tenant_user",
            columnNames = {"category", "instance_name", "tenant_id", "username"}))
public class CredentialGroupEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(columnDefinition = "integer")
  private Long id;

  @Column(nullable = false, length = 64)
  private String category;

  @Column(nullable = false, length = 64)
  private String instanceName;

  @Column(length = 64)
  private String tenantId;

  @Column(nullable = false)
  private String username;

  @Convert(converter = MetaTextEncryptionConverter.class)
  @Column(nullable = false, columnDefinition = "varchar(1536)")
  private String password;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 16)
  private CredentialGroupState state = CredentialGroupState.PENDING;

  @Column private String groupHex;

  public CredentialGroupEntity() {

  }

  public CredentialGroupEntity(
      String category, String instanceName, String tenantId, String username, String password) {
    this.category = category;
    this.instanceName = instanceName;
    this.tenantId = tenantId;
    this.username = username;
    this.password = password;
  }

  public Long getId() {
    return id;
  }

  public void setId(Long id) {
    this.id = id;
  }

  public String getCategory() {
    return category;
  }

  public void setCategory(String category) {
    this.category = category;
  }

  public String getInstanceName() {
    return instanceName;
  }

  public void setInstanceName(String instanceName) {
    this.instanceName = instanceName;
  }

  public String getTenantId() {
    return tenantId;
  }

  public void setTenantId(String tenantId) {
    this.tenantId = tenantId;
  }

  public String getUsername() {
    return username;
  }

  public void setUsername(String username) {
    this.username = username;
  }

  public String getPassword() {
    return password;
  }

  public void setPassword(String password) {
    this.password = password;
  }

  public CredentialGroupState getState() {
    return state;
  }

  public void setState(CredentialGroupState state) {
    this.state = state;
  }

  public String getGroupHex() {
    return groupHex;
  }

  public void setGroupHex(String groupHex) {
    this.groupHex = groupHex;
  }
}
