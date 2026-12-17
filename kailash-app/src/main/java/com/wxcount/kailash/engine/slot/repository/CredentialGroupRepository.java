/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import java.util.Optional;
import java.util.Set;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface CredentialGroupRepository extends JpaRepository<CredentialGroupEntity, Long> {

  @Query(
      "select g from CredentialGroupEntity g where g.category = :category"
          + " and g.instanceName = :instanceName"
          + " and ((:tenantId is null and g.tenantId is null) or g.tenantId = :tenantId)"
          + " and g.username = :username")
  Optional<CredentialGroupEntity> findByKey(
      String category, String instanceName, String tenantId, String username);

  @Modifying
  @Query(
      "update CredentialGroupEntity g set g.slotCount = g.slotCount + 1"
          + " where g.category = :category and g.instanceName = :instanceName"
          + " and ((:tenantId is null and g.tenantId is null) or g.tenantId = :tenantId)"
          + " and g.username = :username")
  int incrementCount(String category, String instanceName, String tenantId, String username);

  @Modifying
  @Query(
      "update CredentialGroupEntity g set g.slotCount = g.slotCount - 1"
          + " where g.category = :category and g.instanceName = :instanceName"
          + " and ((:tenantId is null and g.tenantId is null) or g.tenantId = :tenantId)"
          + " and g.username = :username")
  int decrementCount(String category, String instanceName, String tenantId, String username);

  @Modifying
  @Query(
      "delete from CredentialGroupEntity g where g.category = :category"
          + " and g.instanceName = :instanceName"
          + " and ((:tenantId is null and g.tenantId is null) or g.tenantId = :tenantId)"
          + " and g.username = :username and g.slotCount <= 0")
  int deleteIfZero(String category, String instanceName, String tenantId, String username);

  @Modifying
  @Query(
      "delete from CredentialGroupEntity g where g.category = :category"
          + " and g.instanceName = :instanceName"
          + " and ((:tenantId is null and g.tenantId is null) or g.tenantId = :tenantId)"
          + " and g.username = :username")
  int deleteByKey(String category, String instanceName, String tenantId, String username);

  @Modifying
  @Query(
      "update CredentialGroupEntity g set g.groupHex = :hex"
          + " where g.category = :category and g.instanceName = :instanceName"
          + " and ((:tenantId is null and g.tenantId is null) or g.tenantId = :tenantId)"
          + " and g.username = :username")
  int updateGroupHex(
      String category, String instanceName, String tenantId, String username, String hex);

  @Query(
      "select g.username from CredentialGroupEntity g where g.category = :category"
          + " and g.instanceName = :instanceName")
  Set<String> findUsernamesByCategoryAndInstanceName(String category, String instanceName);

  @Query(
      "select g.instanceName from CredentialGroupEntity g where g.category = :category"
          + " and ((:tenantId is null and g.tenantId is null) or g.tenantId = :tenantId)"
          + " and g.username = :username")
  Set<String> findInstanceNamesByCategoryAndTenantIdAndUsername(
      String category, String tenantId, String username);
}
