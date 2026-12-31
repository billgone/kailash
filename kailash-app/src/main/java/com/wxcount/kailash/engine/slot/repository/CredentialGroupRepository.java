/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CredentialGroupRepository extends JpaRepository<CredentialGroupEntity, Long> {

  interface GroupLocation {
    String getCategory();

    String getInstanceName();
  }

  @Query(
      "select g.category as category, g.instanceName as instanceName"
          + " from CredentialGroupEntity g where g.id = :id")
  Optional<GroupLocation> findLocationById(@Param("id") Long id);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select g from CredentialGroupEntity g where g.id = :id")
  Optional<CredentialGroupEntity> findByIdForUpdate(@Param("id") Long id);

  @Query(
      "select g from CredentialGroupEntity g where g.category = :category"
          + " and g.instanceName = :instanceName"
          + " and ((:tenantId is null and g.tenantId is null) or g.tenantId = :tenantId)"
          + " and g.username = :username")
  Optional<CredentialGroupEntity> findByKey(
      String category, String instanceName, String tenantId, String username);

  @Query(
      "select g.instanceName from CredentialGroupEntity g where g.category = :category"
          + " and ((:tenantId is null and g.tenantId is null) or g.tenantId = :tenantId)"
          + " and g.username = :username")
  Set<String> findInstanceNamesByCategoryAndTenantIdAndUsername(
      String category, String tenantId, String username);
}
