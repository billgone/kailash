/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SnapshotRepository
    extends JpaRepository<SnapshotEntity, Long>, JpaSpecificationExecutor<SnapshotEntity> {

  @Query("select n from SnapshotEntity n where n.snapshotId = :snapshotId")
  Optional<SnapshotEntity> findById(@Param("snapshotId") String snapshotId);

  List<SnapshotEntity> findBySlotId(String slotId);

  void deleteBySlotId(String slotId);

  @Query("select s.snapshotRef from SnapshotEntity s where s.snapshotRef is not null")
  List<String> findAllRefs();

  @Query(
      "select s.snapshotRef from SnapshotEntity s where s.agentId = :agentId"
          + " and s.snapshotRef is not null")
  List<String> findRefsByAgentId(@Param("agentId") String agentId);

  long countByOwner(String owner);

  @Query("select coalesce(sum(s.sizeBytes), 0) from SnapshotEntity s where s.owner = :owner")
  long sumSizeByOwner(@Param("owner") String owner);

  @Query("select coalesce(sum(s.sizeBytes), 0) from SnapshotEntity s")
  long sumAllSizes();

  @Modifying
  @Query("delete from SnapshotEntity n where n.snapshotId = :snapshotId")
  void deleteById(@Param("snapshotId") String snapshotId);
}
