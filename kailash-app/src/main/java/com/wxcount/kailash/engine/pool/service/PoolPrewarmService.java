/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.pool.service;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BaseException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.ServiceUnavailableException;
import com.wxcount.common.misc.NanoIdGenerator;
import com.wxcount.kailash.agentcore.contract.AgentMessages.RegisterRequest.AgentInstanceSpec.WarmupGroup;
import com.wxcount.kailash.engine.agent.repository.AgentRepository;
import com.wxcount.kailash.engine.pool.PoolProperties;
import com.wxcount.kailash.engine.pool.model.PgPoolResourceState;
import com.wxcount.kailash.engine.pool.model.PoolCountProjection;
import com.wxcount.kailash.engine.pool.model.PoolWaitProjection;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import com.wxcount.kailash.engine.slot.repository.PgPoolResourceEntity;
import com.wxcount.kailash.engine.slot.repository.PgPoolResourceRepository;
import com.wxcount.kailash.engine.slot.repository.PgPoolResourceRepository.ResourceNameProjection;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

@Service
@Slf4j
@SuppressWarnings("PMD.CouplingBetweenObjects")
public class PoolPrewarmService {

  private static final String POSTGRESQL = "postgresql";
  private static final String EMPTY_POOL = "EMPTY_POOL";
  private static final List<Long> BACKOFF_SECONDS = List.of(1L, 2L, 5L, 15L, 60L);

  private final PgPoolResourceRepository resources;
  private final AgentRepository agents;
  private final InstanceService instances;
  private final PoolProperties properties;
  private final ObjectMapper mapper;

  public PoolPrewarmService(
      PgPoolResourceRepository resources,
      AgentRepository agents,
      InstanceService instances,
      PoolProperties properties,
      ObjectMapper mapper) {
    this.resources = resources;
    this.agents = agents;
    this.instances = instances;
    this.properties = properties;
    this.mapper = mapper;
  }

  public boolean isEligible(InstanceEntity instance) {
    if (!POSTGRESQL.equals(instance.getCategory())
        || !properties.getEmpty().isEnabled()
        || instance.getCapabilities() == null
        || !instance.getCapabilities().contains(EMPTY_POOL)
        || instance.getPoolCapacity() == null
        || instance.getPoolWarmup() == null
        || instance.getPoolEndpoint() == null
        || instance.getPoolEndpoint().isBlank()) {
      return false;
    }
    return Boolean.TRUE.equals(agents.findPoolEmptyEnabledById(instance.getAgentId()));
  }

  public boolean isReadyForAllocation(InstanceEntity instance) {
    return isEligible(instance) && Boolean.TRUE.equals(instance.isPoolPrewarmCompleted());
  }

  public void markPrewarmCompletedIfReady(InstanceEntity instance) {
    if (Boolean.TRUE.equals(instance.isPoolPrewarmCompleted()) || !isEligible(instance)) {
      return;
    }
    List<PgPoolResourceEntity> existing = resources.findByInstanceNameOrderById(instance.getName());
    for (WarmupGroup group : warmupGroups(instance)) {
      long ready =
          existing.stream()
              .filter(row -> row.getState() == PgPoolResourceState.READY)
              .filter(row -> row.getSchemaSuffix().equals(group.schemaSuffix()))
              .filter(
                  row ->
                      row.isCreateSchemaPrivilege()
                          == Boolean.TRUE.equals(group.createSchemaPrivilege()))
              .count();
      if (ready < group.count()) {
        return;
      }
    }
    instance.setPoolPrewarmCompleted(true);
    instances.save(instance);
    log.info(
        "[pool-prewarm] initial warmup completed, instanceName={}, agentId={}",
        instance.getName(),
        instance.getAgentId());
  }

  public boolean hasWarmupDeficit(InstanceEntity instance) {
    List<PgPoolResourceEntity> existing = resources.findByInstanceNameOrderById(instance.getName());
    for (WarmupGroup group : warmupGroups(instance)) {
      long covered =
          existing.stream()
              .filter(row -> row.getSchemaSuffix().equals(group.schemaSuffix()))
              .filter(
                  row ->
                      row.isCreateSchemaPrivilege()
                          == Boolean.TRUE.equals(group.createSchemaPrivilege()))
              .filter(PoolPrewarmService::countsAsCovered)
              .count();
      if (covered < group.count()) {
        return true;
      }
    }
    return false;
  }

  public String tenantId(String instanceName) {
    InstanceEntity instance =
        instances
            .findInstance(POSTGRESQL, instanceName)
            .orElseThrow(
                () ->
                    new InternalErrorException(
                        SystemErrorCode.ILLEGAL_STATE,
                        "PG pool instance missing: " + instanceName));
    return agents
        .findById(instance.getAgentId())
        .orElseThrow(
            () ->
                new InternalErrorException(
                    SystemErrorCode.ILLEGAL_STATE,
                    "PG pool agent missing: " + instance.getAgentId()))
        .getTenantId();
  }

  public List<InstanceEntity> eligibleInstances(String agentId) {
    return instances.listAgentInstances(agentId).stream()
        .filter(this::isEligible)
        .sorted(Comparator.comparing(InstanceEntity::getName))
        .toList();
  }

  public List<PgPoolResourceEntity> claimMissing(InstanceEntity instance) {
    List<WarmupGroup> groups = warmupGroups(instance);
    List<PgPoolResourceEntity> existing = resources.findByInstanceNameOrderById(instance.getName());
    Set<String> usedNames = usedNames(existing);
    long capacityUsed =
        existing.stream().filter(row -> row.getState() != PgPoolResourceState.DISCARDING).count();
    List<PgPoolResourceEntity> claimed = new ArrayList<>();
    int added = 0;
    for (WarmupGroup group : groups) {
      boolean privilege = Boolean.TRUE.equals(group.createSchemaPrivilege());
      long covered =
          existing.stream()
              .filter(row -> row.getSchemaSuffix().equals(group.schemaSuffix()))
              .filter(row -> row.isCreateSchemaPrivilege() == privilege)
              .filter(PoolPrewarmService::countsAsCovered)
              .count();
      long missing = group.count() - covered;
      for (long i = 0; i < missing; i++) {
        if (capacityUsed + added >= instance.getPoolCapacity()) {
          PgPoolResourceEntity converted =
              claimSurplusReadyForConversion(instance, group.schemaSuffix(), privilege);
          if (converted == null) {
            return claimed;
          }
          claimed.add(converted);
          continue;
        }
        PgPoolResourceEntity row =
            newResource(instance, group.schemaSuffix(), privilege, usedNames, false);
        claimed.add(resources.save(row));
        added++;
      }
    }
    return claimed;
  }

  public PgPoolResourceEntity claimResource(
      InstanceEntity instance,
      String schemaSuffix,
      boolean createSchemaPrivilege,
      boolean coldStart) {
    List<PgPoolResourceEntity> existing = resources.findByInstanceNameOrderById(instance.getName());
    long capacityUsed =
        existing.stream().filter(row -> row.getState() != PgPoolResourceState.DISCARDING).count();
    if (capacityUsed >= instance.getPoolCapacity()) {
      throw new ServiceUnavailableException(
          SlotErrorCode.NO_CAPACITY, "PG pool capacity reached for instance " + instance.getName());
    }
    PgPoolResourceEntity row =
        newResource(instance, schemaSuffix, createSchemaPrivilege, usedNames(existing), coldStart);
    return resources.save(row);
  }

  public PgPoolResourceEntity claimReadyForConversion(
      InstanceEntity instance, String schemaSuffix, boolean createSchemaPrivilege) {
    if (capacityCount(instance.getName()) < instance.getPoolCapacity()) {
      return null;
    }
    PgPoolResourceEntity row =
        resources.lockOldestReadyByInstanceNameForUpdate(instance.getName()).orElse(null);
    return row == null ? null : convertReady(instance, row, schemaSuffix, createSchemaPrivilege);
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  public PgPoolResourceEntity claimSurplusReadyForConversion(
      InstanceEntity instance, String schemaSuffix, boolean createSchemaPrivilege) {
    if (capacityCount(instance.getName()) < instance.getPoolCapacity()) {
      return null;
    }
    List<WarmupGroup> groups = warmupGroups(instance);
    Map<GroupKey, Long> required = new HashMap<>();
    for (WarmupGroup group : groups) {
      required.put(groupKey(group), group.count().longValue());
    }
    List<PgPoolResourceEntity> existing = resources.findByInstanceNameOrderById(instance.getName());
    Map<GroupKey, Long> covered = new HashMap<>();
    for (PgPoolResourceEntity row : existing) {
      if (countsAsCovered(row)) {
        covered.merge(groupKey(row), 1L, Long::sum);
      }
    }
    PgPoolResourceEntity candidate =
        existing.stream()
            .filter(row -> row.getState() == PgPoolResourceState.READY)
            .filter(
                row ->
                    covered.getOrDefault(groupKey(row), 0L)
                        > required.getOrDefault(groupKey(row), 0L))
            .min(
                Comparator.comparing(
                        PgPoolResourceEntity::getLastUsedAt,
                        Comparator.nullsFirst(Comparator.naturalOrder()))
                    .thenComparing(PgPoolResourceEntity::getId))
            .orElse(null);
    if (candidate == null) {
      return null;
    }
    PgPoolResourceEntity locked = resources.findByIdForUpdate(candidate.getId()).orElse(null);
    if (locked == null || locked.getState() != PgPoolResourceState.READY) {
      return null;
    }
    return convertReady(instance, locked, schemaSuffix, createSchemaPrivilege);
  }

  private PgPoolResourceEntity convertReady(
      InstanceEntity instance,
      PgPoolResourceEntity row,
      String schemaSuffix,
      boolean createSchemaPrivilege) {
    List<PgPoolResourceEntity> existing = resources.findByInstanceNameOrderById(instance.getName());
    Set<String> usedNames = usedNames(existing);
    Instant now = Instant.now();
    row.setSchemaSuffix(schemaSuffix);
    row.setCreateSchemaPrivilege(createSchemaPrivilege);
    row.setState(PgPoolResourceState.PREPARING);
    row.setPrepareEndpoint(instance.getEndpoint());
    row.setPreparePoolEndpoint(instance.getPoolEndpoint());
    row.setNextSchemaName(nextSchema(schemaSuffix, usedNames));
    row.setNextRoleName(nextRole(usedNames));
    row.setNextPassword(nextPassword());
    row.setCurrentAttempt(row.getCurrentAttempt() + 1);
    row.setAttemptStartedAt(now);
    row.setLastUsedAt(null);
    row.setLastError(null);
    row.setErrorSince(null);
    row.setConsecutiveFailures(0);
    row.setUnrecoverableNotified(false);
    row.setNextRetryAt(null);
    row.setUpdatedAt(now);
    return resources.saveAndFlush(row);
  }

  public Optional<PgPoolResourceEntity> findById(String id) {
    return resources.findById(id);
  }

  public List<PgPoolResourceEntity> findByInstanceName(String instanceName) {
    return resources.findByInstanceNameOrderById(instanceName);
  }

  public List<PgPoolResourceEntity> findReady(
      String instanceName, String schemaSuffix, boolean createSchemaPrivilege) {
    return resources.findByInstanceNameAndSchemaSuffixAndCreateSchemaPrivilegeAndStateOrderById(
        instanceName, schemaSuffix, createSchemaPrivilege, PgPoolResourceState.READY);
  }

  public boolean claimReady(String resourceId) {
    return resources.claimReady(resourceId, Instant.now()) == 1;
  }

  public boolean completeRevoke(
      String resourceId, long generation, long attempt, Instant releasedAt, boolean discard) {
    return resources.completeRevoke(resourceId, generation, attempt, releasedAt, discard) == 1;
  }

  public boolean failRevoke(
      String resourceId, long generation, long attempt, String reason, Instant now) {
    return resources.failRevoke(resourceId, generation, attempt, reason, now) == 1;
  }

  public long requireAttempt(String resourceId) {
    return resources
        .findById(resourceId)
        .orElseThrow(
            () ->
                new InternalErrorException(
                    SystemErrorCode.ILLEGAL_STATE,
                    "pool resource missing while resolving attempt: " + resourceId))
        .getCurrentAttempt();
  }

  public record PoolWorkItem(
      String resourceId, String instanceName, PgPoolResourceState state, boolean orphan) {}

  public List<PoolWorkItem> workerCandidates(Instant now, Instant leaseCutoff) {
    List<PoolWorkItem> items = new ArrayList<>();
    for (PgPoolResourceEntity row :
        resources.findWorkerCandidates(
            List.of(
                PgPoolResourceState.PREPARING,
                PgPoolResourceState.RECYCLING,
                PgPoolResourceState.DISCARDING),
            now,
            leaseCutoff)) {
      items.add(new PoolWorkItem(row.getId(), row.getInstanceName(), row.getState(), false));
    }
    for (PgPoolResourceEntity row : resources.findOrphanInUse()) {
      items.add(new PoolWorkItem(row.getId(), row.getInstanceName(), row.getState(), true));
    }
    for (PgPoolResourceEntity row : resources.findOrphanRevoking()) {
      if (!items.stream().anyMatch(item -> item.resourceId().equals(row.getId()))) {
        items.add(new PoolWorkItem(row.getId(), row.getInstanceName(), row.getState(), false));
      }
    }
    return items;
  }

  public Optional<PgPoolResourceEntity> claimWorker(
      String resourceId, Instant now, Instant leaseCutoff) {
    int claimed =
        resources.claimForWorker(
            resourceId,
            List.of(
                PgPoolResourceState.PREPARING,
                PgPoolResourceState.RECYCLING,
                PgPoolResourceState.DISCARDING),
            now,
            leaseCutoff);
    return claimed == 1 ? resources.findById(resourceId) : Optional.empty();
  }

  public Optional<PgPoolResourceEntity> claimRevoking(
      String resourceId, Instant now, Instant leaseCutoff) {
    int claimed = resources.claimDisabledRevokeForWorker(resourceId, now, leaseCutoff);
    return claimed == 1 ? resources.findById(resourceId) : Optional.empty();
  }

  public Optional<PgPoolResourceEntity> claimOrphanRevoking(
      String resourceId, Instant now, Instant leaseCutoff) {
    int claimed = resources.claimOrphanRevokeForWorker(resourceId, now, leaseCutoff);
    return claimed == 1 ? resources.findById(resourceId) : Optional.empty();
  }

  public boolean claimOrphanInUse(String resourceId, Instant now) {
    return resources.claimOrphanInUse(resourceId, now) == 1;
  }

  public boolean completeDisabledRevoke(String resourceId, long attempt, Instant now) {
    return resources.completeDisabledRevoke(resourceId, attempt, now) == 1;
  }

  public List<PgPoolResourceEntity> disableReady(InstanceEntity instance, Instant now) {
    List<PgPoolResourceEntity> rows =
        new ArrayList<>(
            resources.lockByInstanceAndStateForUpdate(
                instance.getName(), PgPoolResourceState.READY));
    rows.addAll(
        resources.lockByInstanceAndStateForUpdate(
            instance.getName(), PgPoolResourceState.DISABLED));
    for (PgPoolResourceEntity row : rows) {
      row.setPrepareEndpoint(instance.getEndpoint());
      row.setPreparePoolEndpoint(instance.getPoolEndpoint());
      row.setDisablePending(false);
      row.setState(PgPoolResourceState.DISCARDING);
      row.setDiscardedAt(now);
      row.setCleanupConfirmedAt(null);
      row.setAttemptStartedAt(null);
      row.setNextRetryAt(null);
      row.setUpdatedAt(now);
      resources.save(row);
    }
    return rows;
  }

  public int enableDisabled(String instanceName, Instant now) {
    List<PgPoolResourceEntity> rows =
        resources.lockByInstanceAndStateForUpdate(instanceName, PgPoolResourceState.DISABLED);
    Set<String> usedNames = usedNames(resources.findByInstanceNameOrderById(instanceName));
    for (PgPoolResourceEntity row : rows) {
      if (row.getNextSchemaName() == null) {
        row.setNextSchemaName(nextSchema(row.getSchemaSuffix(), usedNames));
      }
      if (row.getNextRoleName() == null) {
        row.setNextRoleName(nextRole(usedNames));
      }
      if (row.getNextPassword() == null) {
        row.setNextPassword(nextPassword());
      }
      row.setState(PgPoolResourceState.RECYCLING);
      row.setAttemptStartedAt(null);
      row.setNextRetryAt(null);
      row.setUpdatedAt(now);
      resources.save(row);
    }
    return rows.size();
  }

  public void ensureNextIdentity(PgPoolResourceEntity row) {
    if (row.getState() != PgPoolResourceState.RECYCLING
        || (row.getNextSchemaName() != null
            && row.getNextRoleName() != null
            && row.getNextPassword() != null)) {
      return;
    }
    fillNextIdentity(row);
    resources.saveAndFlush(row);
  }

  private void fillNextIdentity(PgPoolResourceEntity row) {
    if (row.getNextSchemaName() != null
        && row.getNextRoleName() != null
        && row.getNextPassword() != null) {
      return;
    }
    Set<String> usedNames =
        usedProjectionNames(resources.findNamesByInstanceName(row.getInstanceName()));
    if (row.getNextSchemaName() == null) {
      row.setNextSchemaName(nextSchema(row.getSchemaSuffix(), usedNames));
    }
    if (row.getNextRoleName() == null) {
      row.setNextRoleName(nextRole(usedNames));
    }
    if (row.getNextPassword() == null) {
      row.setNextPassword(nextPassword());
    }
  }

  public int shrinkReady(String instanceName, int excess, Instant now) {
    if (excess <= 0) {
      return 0;
    }
    List<PgPoolResourceEntity> rows =
        new ArrayList<>(
            resources.lockByInstanceAndStateForUpdate(instanceName, PgPoolResourceState.READY));
    rows.sort(
        Comparator.comparing(
                PgPoolResourceEntity::getLastUsedAt,
                Comparator.nullsFirst(Comparator.naturalOrder()))
            .thenComparing(PgPoolResourceEntity::getId));
    int changed = 0;
    for (PgPoolResourceEntity row : rows) {
      if (changed >= excess) {
        break;
      }
      if (resources.markDiscardingReady(row.getId(), now) == 1) {
        changed++;
      }
    }
    return changed;
  }

  public List<PgPoolResourceEntity> unrecoverable(Instant cutoff) {
    return resources.findUnrecoverable(cutoff);
  }

  public List<PgPoolResourceEntity> expiredDiscardTombstones(Instant cutoff) {
    return resources.lockExpiredDiscardTombstonesForUpdate(cutoff);
  }

  public List<PoolCountProjection> resourceCounts() {
    return resources.countByInstanceAndState();
  }

  public List<PoolWaitProjection> oldestWaits() {
    return resources.oldestWaitByInstanceAndState();
  }

  public long capacityCount(String instanceName) {
    return resources.countByInstanceNameAndStateNot(instanceName, PgPoolResourceState.DISCARDING);
  }

  public boolean hasActiveReference(String resourceId) {
    return resources.countActiveReferences(resourceId) > 0;
  }

  public Optional<PgPoolResourceEntity> lockById(String id) {
    return resources.findByIdForUpdate(id);
  }

  public PgPoolResourceEntity save(PgPoolResourceEntity row) {
    return resources.save(row);
  }

  public void saveAndFlush(PgPoolResourceEntity row) {
    resources.saveAndFlush(row);
  }

  public void delete(PgPoolResourceEntity row) {
    resources.delete(row);
  }

  public int recycleForAddressChange(
      InstanceEntity instance, String previousEndpoint, String previousPoolEndpoint) {
    List<PgPoolResourceEntity> recyclable =
        resources.lockRecyclableByInstanceNameForUpdate(instance.getName());
    Set<String> usedNames = usedNames(resources.findByInstanceNameOrderById(instance.getName()));
    for (PgPoolResourceEntity row : recyclable) {
      markRecycling(row, usedNames, previousEndpoint, previousPoolEndpoint);
    }
    return recyclable.size();
  }

  private void markRecycling(
      PgPoolResourceEntity row,
      Set<String> usedNames,
      String previousEndpoint,
      String previousPoolEndpoint) {
    boolean invalidateInFlightRecycle = row.getState() == PgPoolResourceState.RECYCLING;
    if (row.getState() == PgPoolResourceState.DISABLED) {
      if (row.getPrepareEndpoint() == null) {
        row.setPrepareEndpoint(previousEndpoint);
      }
      if (row.getPreparePoolEndpoint() == null) {
        row.setPreparePoolEndpoint(previousPoolEndpoint);
      }
      if (row.getNextSchemaName() == null) {
        row.setNextSchemaName(nextSchema(row.getSchemaSuffix(), usedNames));
      }
      if (row.getNextRoleName() == null) {
        row.setNextRoleName(nextRole(usedNames));
      }
      if (row.getNextPassword() == null) {
        row.setNextPassword(nextPassword());
      }
      row.setAttemptStartedAt(null);
      row.setNextRetryAt(null);
      row.setUpdatedAt(Instant.now());
      resources.save(row);
      return;
    }
    if (row.getState() == PgPoolResourceState.READY) {
      row.setPrepareEndpoint(previousEndpoint);
      row.setPreparePoolEndpoint(previousPoolEndpoint);
      row.setNextSchemaName(nextSchema(row.getSchemaSuffix(), usedNames));
      row.setNextRoleName(nextRole(usedNames));
      row.setNextPassword(nextPassword());
    } else {
      if (row.getPrepareEndpoint() == null) {
        row.setPrepareEndpoint(previousEndpoint);
      }
      if (row.getPreparePoolEndpoint() == null) {
        row.setPreparePoolEndpoint(previousPoolEndpoint);
      }
      if (row.getNextSchemaName() == null) {
        row.setNextSchemaName(nextSchema(row.getSchemaSuffix(), usedNames));
      }
      if (row.getNextRoleName() == null) {
        row.setNextRoleName(nextRole(usedNames));
      }
      if (row.getNextPassword() == null) {
        row.setNextPassword(nextPassword());
      }
    }
    row.setState(PgPoolResourceState.RECYCLING);
    if (invalidateInFlightRecycle) {
      row.setCurrentAttempt(row.getCurrentAttempt() + 1);
    }
    row.setAttemptStartedAt(null);
    row.setNextRetryAt(null);
    row.setUpdatedAt(Instant.now());
    resources.save(row);
  }

  public static boolean countsAsCovered(PgPoolResourceEntity row) {
    return row.getState() == PgPoolResourceState.READY
        || row.getState() == PgPoolResourceState.PREPARING
        || row.getState() == PgPoolResourceState.RECYCLING;
  }

  public static Instant retryAt(long consecutiveFailures, Duration maximum) {
    int index = (int) Math.min(Math.max(consecutiveFailures - 1, 0), BACKOFF_SECONDS.size() - 1);
    long seconds = BACKOFF_SECONDS.get(index);
    Duration backoff = Duration.ofSeconds(seconds);
    if (maximum != null && maximum.compareTo(backoff) < 0) {
      backoff = maximum;
    }
    return Instant.now().plus(backoff);
  }

  public static String safeFailure(RuntimeException failure) {
    StringBuilder reason = new StringBuilder(failure.getClass().getSimpleName());
    if (failure instanceof BaseException base && base.getErrorCode() != null) {
      reason.append(':').append(base.getErrorCode().messageKey());
    }
    for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
      if (cause instanceof SQLException sql && sql.getSQLState() != null) {
        reason.append(":SQLSTATE=").append(sql.getSQLState());
        break;
      }
    }
    return reason.toString();
  }

  private record GroupKey(String schemaSuffix, boolean createSchemaPrivilege) {}

  private static GroupKey groupKey(WarmupGroup group) {
    return new GroupKey(group.schemaSuffix(), Boolean.TRUE.equals(group.createSchemaPrivilege()));
  }

  private static GroupKey groupKey(PgPoolResourceEntity row) {
    return new GroupKey(row.getSchemaSuffix(), row.isCreateSchemaPrivilege());
  }

  private List<WarmupGroup> warmupGroups(InstanceEntity instance) {
    try {
      List<WarmupGroup> groups =
          mapper.readValue(instance.getPoolWarmup(), new TypeReference<>() {});
      if (groups == null || groups.isEmpty()) {
        throw corruptWarmup(instance, "warmup list is empty");
      }
      return groups;
    } catch (JacksonException | IllegalArgumentException e) {
      throw corruptWarmup(instance, "warmup list is not valid JSON");
    }
  }

  private static InternalErrorException corruptWarmup(InstanceEntity instance, String detail) {
    return new InternalErrorException(
        SystemErrorCode.ILLEGAL_STATE,
        "corrupt pool warmup declaration for instance " + instance.getName() + ": " + detail);
  }

  private PgPoolResourceEntity newResource(
      InstanceEntity instance,
      String schemaSuffix,
      boolean privilege,
      Set<String> usedNames,
      boolean coldStart) {
    Instant now = Instant.now();
    PgPoolResourceEntity row = new PgPoolResourceEntity();
    row.setId(NanoIdGenerator.next("pool-"));
    row.setInstanceName(instance.getName());
    row.setSchemaSuffix(schemaSuffix);
    row.setCreateSchemaPrivilege(privilege);
    row.setState(PgPoolResourceState.PREPARING);
    row.setGeneration(0);
    row.setPrepareEndpoint(instance.getEndpoint());
    row.setPreparePoolEndpoint(instance.getPoolEndpoint());
    row.setNextSchemaName(nextSchema(schemaSuffix, usedNames));
    row.setNextRoleName(nextRole(usedNames));
    row.setNextPassword(nextPassword());
    row.setCurrentAttempt(1);
    row.setAttemptStartedAt(now);
    row.setCreatedAt(now);
    row.setUpdatedAt(now);
    row.setLastUsedAt(coldStart ? null : now);
    return row;
  }

  private static Set<String> usedNames(List<PgPoolResourceEntity> rows) {
    Set<String> names = new HashSet<>();
    for (PgPoolResourceEntity row : rows) {
      addName(names, row.getSchemaName());
      addName(names, row.getRoleName());
      addName(names, row.getNextSchemaName());
      addName(names, row.getNextRoleName());
    }
    return names;
  }

  private static Set<String> usedProjectionNames(List<ResourceNameProjection> rows) {
    Set<String> names = new HashSet<>();
    for (ResourceNameProjection row : rows) {
      addName(names, row.getSchemaName());
      addName(names, row.getRoleName());
      addName(names, row.getNextSchemaName());
      addName(names, row.getNextRoleName());
    }
    return names;
  }

  private static void addName(Set<String> names, String name) {
    if (name != null) {
      names.add(name);
    }
  }

  private static String nextSchema(String suffix, Set<String> usedNames) {
    String candidate;
    do {
      candidate = "kp_" + randomHex() + "_" + suffix;
    } while (!usedNames.add(candidate));
    return candidate;
  }

  private static String nextRole(Set<String> usedNames) {
    String candidate;
    do {
      candidate = "kp_" + randomHex();
    } while (!usedNames.add(candidate));
    return candidate;
  }

  private static String randomHex() {
    return UUID.randomUUID().toString().replace("-", "").substring(0, 8);
  }

  private static String nextPassword() {
    return UUID.randomUUID().toString().replace("-", "");
  }
}
