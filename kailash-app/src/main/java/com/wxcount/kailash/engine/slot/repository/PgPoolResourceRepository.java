/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import com.wxcount.kailash.engine.pool.model.PgPoolResourceState;
import com.wxcount.kailash.engine.pool.model.PoolCountProjection;
import com.wxcount.kailash.engine.pool.model.PoolWaitProjection;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PgPoolResourceRepository
    extends JpaRepository<PgPoolResourceEntity, String>, PgPoolResourceRepositoryCustom {

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      "update PgPoolResourceEntity r set r.state = 'IN_USE', r.lastUsedAt = :now, r.updatedAt ="
          + " :now where r.id = :id and r.state = 'READY'")
  int claimReady(@Param("id") String id, @Param("now") Instant now);

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      "update PgPoolResourceEntity r set r.state = case when :discard = true then 'DISCARDING' else"
          + " 'RECYCLING' end,"
          + " r.discardedAt = case when :discard = true then :releasedAt else r.discardedAt end,"
          + " r.cleanupConfirmedAt = case when :discard = true then null else r.cleanupConfirmedAt end,"
          + " r.releasedAt = :releasedAt, r.updatedAt = :releasedAt, r.lastError = null,"
          + " r.errorSince = null, r.consecutiveFailures = 0, r.unrecoverableNotified = false,"
          + " r.disablePending = false, r.attemptStartedAt = null, r.nextRetryAt = null"
          + " where r.id = :id and r.generation = :generation and r.currentAttempt = :attempt"
          + " and r.state = 'REVOKING'")
  int completeRevoke(
      @Param("id") String id,
      @Param("generation") long generation,
      @Param("attempt") long attempt,
      @Param("releasedAt") Instant releasedAt,
      @Param("discard") boolean discard);

  default int completeRevoke(String id, long generation, long attempt, Instant releasedAt) {
    return completeRevoke(id, generation, attempt, releasedAt, false);
  }

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      "update PgPoolResourceEntity r set"
          + " r.errorSince = case when r.lastError is null or r.lastError <> :reason"
          + " or r.errorSince is null then :now else r.errorSince end,"
          + " r.consecutiveFailures = r.consecutiveFailures + 1,"
          + " r.unrecoverableNotified = case when r.lastError is null or r.lastError <> :reason"
          + " or r.errorSince is null then false else r.unrecoverableNotified end,"
          + " r.lastError = :reason, r.updatedAt = :now"
          + " where r.id = :id and r.generation = :generation and r.currentAttempt = :attempt"
          + " and r.state = 'REVOKING'")
  int failRevoke(
      @Param("id") String id,
      @Param("generation") long generation,
      @Param("attempt") long attempt,
      @Param("reason") String reason,
      @Param("now") Instant now);

  @Query(
      "select count(r) from PgPoolResourceEntity r where r.instanceName = :instanceName"
          + " and r.state not in ('READY', 'DISCARDING')")
  long countLeasedByInstanceName(@Param("instanceName") String instanceName);

  List<PgPoolResourceEntity>
      findByInstanceNameAndSchemaSuffixAndCreateSchemaPrivilegeAndStateOrderById(
          String instanceName,
          String schemaSuffix,
          boolean createSchemaPrivilege,
          PgPoolResourceState state);

  List<PgPoolResourceEntity> findByInstanceNameOrderById(String instanceName);

  List<ResourceNameProjection> findNamesByInstanceName(String instanceName);

  interface ResourceNameProjection {
    String getSchemaName();

    String getRoleName();

    String getNextSchemaName();

    String getNextRoleName();
  }

  long countByInstanceNameAndStateNot(String instanceName, PgPoolResourceState state);

  boolean existsByInstanceName(String instanceName);

  long countByInstanceName(String instanceName);

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      "update PgPoolResourceEntity r set r.currentAttempt = r.currentAttempt + 1,"
          + " r.attemptStartedAt = :now, r.cleanupConfirmedAt = null"
          + " where r.id = :id and r.state in :states"
          + " and (r.state != 'DISCARDING' or r.cleanupConfirmedAt is null or r.nextRetryAt <= :now)"
          + " and (r.nextRetryAt is null or r.nextRetryAt <= :now)"
          + " and (r.attemptStartedAt is null or r.attemptStartedAt <= :leaseCutoff)")
  int claimForWorker(
      @Param("id") String id,
      @Param("states") Collection<PgPoolResourceState> states,
      @Param("now") Instant now,
      @Param("leaseCutoff") Instant leaseCutoff);

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      "update PgPoolResourceEntity r set r.currentAttempt = r.currentAttempt + 1,"
          + " r.attemptStartedAt = :now where r.id = :id and r.state = 'REVOKING'"
          + " and r.disablePending = true"
          + " and (r.nextRetryAt is null or r.nextRetryAt <= :now)"
          + " and (r.attemptStartedAt is null or r.attemptStartedAt <= :leaseCutoff)")
  int claimDisabledRevokeForWorker(
      @Param("id") String id, @Param("now") Instant now, @Param("leaseCutoff") Instant leaseCutoff);

  @Query(
      "select r from PgPoolResourceEntity r where r.state in :states"
          + " and (r.state != 'DISCARDING' or r.cleanupConfirmedAt is null or r.nextRetryAt <= :now)"
          + " and (r.nextRetryAt is null or r.nextRetryAt <= :now)"
          + " and (r.attemptStartedAt is null or r.attemptStartedAt <= :leaseCutoff)"
          + " order by r.instanceName, r.id")
  List<PgPoolResourceEntity> findWorkerCandidates(
      @Param("states") Collection<PgPoolResourceState> states,
      @Param("now") Instant now,
      @Param("leaseCutoff") Instant leaseCutoff);

  @Query(
      "select r from PgPoolResourceEntity r where r.state = 'IN_USE' and not exists (select"
          + " s.slotId from SlotEntity s where s.poolResourceId = r.id and s.status in"
          + " ('ALLOCATED','PROVISIONED','ALLOCATING','PROVISIONING','RELEASING','SNAPSHOTTING','RESTORING'))")
  List<PgPoolResourceEntity> findOrphanInUse();

  @Query(
      "select r from PgPoolResourceEntity r where r.state = 'REVOKING'"
          + " and (r.disablePending = true or r.releasedAt is not null)"
          + " and not exists (select s.slotId from SlotEntity s where s.poolResourceId = r.id and"
          + " s.status in"
          + " ('ALLOCATED','PROVISIONED','ALLOCATING','PROVISIONING','RELEASING','SNAPSHOTTING','RESTORING'))")
  List<PgPoolResourceEntity> findOrphanRevoking();

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      "update PgPoolResourceEntity r set r.state = 'REVOKING', r.disablePending = false,"
          + " r.releasedAt = :now, r.currentAttempt = r.currentAttempt"
          + " + 1, r.attemptStartedAt = :now, r.updatedAt = :now where r.id = :id and r.state ="
          + " 'IN_USE'")
  int claimOrphanInUse(@Param("id") String id, @Param("now") Instant now);

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      "update PgPoolResourceEntity r set r.currentAttempt = r.currentAttempt + 1,"
          + " r.attemptStartedAt = :now where r.id = :id and r.state = 'REVOKING'"
          + " and r.disablePending = false and r.releasedAt is not null"
          + " and (r.nextRetryAt is null or r.nextRetryAt <= :now)"
          + " and (r.attemptStartedAt is null or r.attemptStartedAt <= :leaseCutoff)")
  int claimOrphanRevokeForWorker(
      @Param("id") String id, @Param("now") Instant now, @Param("leaseCutoff") Instant leaseCutoff);

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      "update PgPoolResourceEntity r set r.state = 'DISABLED', r.lastError = null, r.errorSince ="
          + " null, r.consecutiveFailures = 0, r.unrecoverableNotified = false, r.disablePending ="
          + " false, r.nextRetryAt = null, r.attemptStartedAt = null, r.updatedAt = :now where r.id"
          + " = :id and r.currentAttempt = :attempt and r.state = 'REVOKING' and r.disablePending ="
          + " true")
  int completeDisabledRevoke(
      @Param("id") String id, @Param("attempt") long attempt, @Param("now") Instant now);

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      "update PgPoolResourceEntity r set r.state = 'DISCARDING', r.discardedAt = :now,"
          + " r.cleanupConfirmedAt = null, r.attemptStartedAt = null,"
          + " r.nextRetryAt = null, r.updatedAt = :now"
          + " where r.id = :id and r.state = 'READY'")
  int markDiscardingReady(@Param("id") String id, @Param("now") Instant now);

  @Query(
      "select r from PgPoolResourceEntity r where r.lastError is not null"
          + " and r.errorSince is not null and r.errorSince <= :cutoff")
  List<PgPoolResourceEntity> findUnrecoverable(@Param("cutoff") Instant cutoff);

  List<PgPoolResourceEntity> findByState(PgPoolResourceState state);

  @Query(
      "select count(s) from SlotEntity s where s.poolResourceId = :resourceId and s.status in"
          + " ('ALLOCATED','PROVISIONED','ALLOCATING','PROVISIONING','RELEASING','SNAPSHOTTING','RESTORING')")
  long countActiveReferences(@Param("resourceId") String resourceId);

  @Query(
      "select r.instanceName as instanceName, r.state as state, count(r) as resourceCount"
          + " from PgPoolResourceEntity r group by r.instanceName, r.state")
  List<PoolCountProjection> countByInstanceAndState();

  @Query(
      "select r.instanceName as instanceName, r.state as state, min(case"
          + " when r.lastError is not null and r.errorSince is not null then r.errorSince"
          + " when r.state = 'RECYCLING' and r.releasedAt is not null then r.releasedAt"
          + " when r.attemptStartedAt is not null then r.attemptStartedAt"
          + " else r.updatedAt end) as minWaitSince"
          + " from PgPoolResourceEntity r"
          + " where r.state != 'DISCARDING' or r.cleanupConfirmedAt is null"
          + " group by r.instanceName, r.state")
  List<PoolWaitProjection> oldestWaitByInstanceAndState();
}
