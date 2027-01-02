/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import com.wxcount.kailash.engine.slot.service.SlotService;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SlotRepository
    extends JpaRepository<SlotEntity, Long>, JpaSpecificationExecutor<SlotEntity> {

  @Query("select s from SlotEntity s where s.slotId = :slotId")
  Optional<SlotEntity> findById(@Param("slotId") String slotId);

  Optional<SlotEntity> findFirstByPoolResourceIdAndStatus(String poolResourceId, SlotStatus status);

  @Query("select count(s) > 0 from SlotEntity s where s.slotId = :slotId")
  boolean existsById(@Param("slotId") String slotId);

  @Modifying
  @Query("delete from SlotEntity s where s.slotId = :slotId")
  void deleteById(@Param("slotId") String slotId);

  long countByCategory(String category);

  long countByOwner(String owner);

  @Query(
      "select count(s) from SlotEntity s where s.category = :category and s.instanceName ="
          + " :instanceName and s.poolResourceId is null")
  long countByInstanceNameAndPoolResourceIdIsNull(
      @Param("category") String category, @Param("instanceName") String instanceName);

  long countByTenantIdAndProvider(String tenantId, boolean provider);

  List<SlotEntity> findByExpiresAtLessThanOrderByExpiresAtAsc(Instant now);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select s from SlotEntity s where s.slotId = :slotId")
  Optional<SlotEntity> findBySlotIdForUpdate(@Param("slotId") String slotId);

  @Modifying
  @Query(
      "update SlotEntity s set s.status = :next, s.prevStatus = :expected, s.stateChangedAt = :now"
          + " where s.slotId = :slotId and s.status = :expected")
  int claimTransition(
      @Param("slotId") String slotId,
      @Param("expected") SlotStatus expected,
      @Param("next") SlotStatus next,
      @Param("now") Instant now);

  @Modifying
  @Query(
      "update SlotEntity s set s.status = :next, s.prevStatus = s.status, s.stateChangedAt = :now"
          + " where s.slotId = :slotId and s.status not in :transitional")
  int claimRelease(
      @Param("slotId") String slotId,
      @Param("next") SlotStatus next,
      @Param("transitional") Collection<SlotStatus> transitional,
      @Param("now") Instant now);

  @Modifying
  @Query(
      "update SlotEntity s set s.resourceGeneration = s.resourceGeneration"
          + " where s.slotId = :slotId and s.resourceGeneration = :expectedGeneration")
  int guardResourceGeneration(
      @Param("slotId") String slotId, @Param("expectedGeneration") long expectedGeneration);

  @Modifying
  @Query(
      "update SlotEntity s set s.stateChangedAt = :now"
          + " where s.slotId = :slotId and s.status = :status and s.stateChangedAt < :cutoff")
  int claimStuck(
      @Param("slotId") String slotId,
      @Param("status") SlotStatus status,
      @Param("cutoff") Instant cutoff,
      @Param("now") Instant now);

  @Query("select s from SlotEntity s where s.status in :states and s.stateChangedAt < :cutoff")
  List<SlotEntity> findStuckTransitional(
      @Param("states") Collection<SlotStatus> states, @Param("cutoff") Instant cutoff);

  @Modifying
  @Query(
      "update SlotEntity s set s.status = com.wxcount.kailash.sdk.dto.SlotStatus.FAILED,"
          + " s.prevStatus = null, s.stateChangedAt = :now"
          + " where s.slotId = :slotId and s.status in :eligible")
  int markFailedIfStatusIn(
      @Param("slotId") String slotId,
      @Param("eligible") Collection<SlotStatus> eligible,
      @Param("now") Instant now);

  @Query(
      "select s.resourceName from SlotEntity s"
          + " where s.category = :category and s.instanceName = :instanceName")
  List<String> findResourceNames(
      @Param("category") String category, @Param("instanceName") String instanceName);

  List<SlotEntity> findByCategoryAndInstanceName(String category, String instanceName);

  boolean existsByCategoryAndInstanceNameAndStatusIn(
      String category, String instanceName, Collection<SlotStatus> statuses);

  List<SlotEntity> findBySlotIdIn(Collection<String> slotIds);

  Optional<SlotEntity> findByOwnerAndCategoryAndIdempotencyKey(
      String owner, String category, String idempotencyKey);

  List<SlotEntity> findByStatusIn(Collection<SlotStatus> statuses);

  List<SlotEntity> findByCredentialGroupIdAndCredentialGroupLeftAtIsNullAndStatusNot(
      Long credentialGroupId, SlotStatus status);

  boolean existsByCredentialGroupId(Long credentialGroupId);

  List<SlotEntity> findByCredentialGroupIdAndStatusOrderByCreatedAtAscSlotIdAsc(
      Long credentialGroupId, SlotStatus status);
}
