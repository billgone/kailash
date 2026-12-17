/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.placement.repository;

import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AffinityRepository
    extends JpaRepository<AffinityEntity, AffinityEntity.AffinityId> {

  Optional<AffinityEntity> findByTenantIdAndClientIdAndCategory(
      String tenantId, String clientId, String category);

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query("delete from AffinityEntity a where a.updatedAt < :cutoff")
  int deleteByUpdatedAtBefore(@Param("cutoff") Instant cutoff);
}
