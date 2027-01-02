/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.facade;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.common.misc.NanoIdGenerator;
import com.wxcount.kailash.engine.agent.AgentOperationProperties;
import com.wxcount.kailash.engine.audit.service.AuditEventRecord;
import com.wxcount.kailash.engine.audit.service.AuditService;
import com.wxcount.kailash.engine.auth.service.Authz;
import com.wxcount.kailash.engine.config.KailashMetaJson;
import com.wxcount.kailash.engine.placement.service.PlacementIdentity;
import com.wxcount.kailash.engine.pool.PoolLogContext;
import com.wxcount.kailash.engine.pool.PoolMetrics;
import com.wxcount.kailash.engine.pool.PoolProperties;
import com.wxcount.kailash.engine.pool.model.PgPoolResourceState;
import com.wxcount.kailash.engine.pool.model.PoolCountProjection;
import com.wxcount.kailash.engine.pool.model.PoolWaitProjection;
import com.wxcount.kailash.engine.pool.service.PoolLateResultHandler;
import com.wxcount.kailash.engine.pool.service.PoolPrewarmService;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import com.wxcount.kailash.engine.slot.repository.PgPoolResourceEntity;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.engine.slot.service.SlotDriverResolver;
import com.wxcount.kailash.engine.slot.service.SlotService;
import com.wxcount.kailash.sdk.audit.AuditEventType;
import com.wxcount.kailash.sdk.audit.TriggerSource;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.AcquireRequest;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.PgPoolInstanceView;
import com.wxcount.kailash.sdk.dto.PoolAction;
import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import io.micrometer.core.instrument.Timer;
import jakarta.annotation.PostConstruct;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

@Component
@Slf4j
@SuppressWarnings({
  "PMD.CouplingBetweenObjects",
  "PMD.ExcessiveParameterList",
  "PMD.ExcessivePublicCount"
})
public class PoolFacade implements PoolLateResultHandler {

  private static final String POSTGRESQL = "postgresql";

  private final PoolPrewarmService prewarmService;
  private final InstanceService instances;
  private final SlotDriverResolver driverResolver;
  private final PoolProperties properties;
  private final ObjectMapper mapper;
  private final AuditService auditService;
  private final PoolMetrics poolMetrics;
  private final ObjectFactory<PoolFacade> self;
  private final Set<String> pendingAgents = ConcurrentHashMap.newKeySet();
  private final Set<String> inFlightWorkers = ConcurrentHashMap.newKeySet();
  private final Map<String, AtomicInteger> inFlightByInstance = new ConcurrentHashMap<>();
  private final Map<PoolWaitWarningKey, Instant> oldestWaitWarnings = new ConcurrentHashMap<>();
  private final ReentrantLock workerReservationLock = new ReentrantLock();
  private final ReentrantLock metricsRefreshLock = new ReentrantLock();

  @Autowired private ObjectProvider<SlotService> slotServices;

  @Autowired(required = false)
  private AgentOperationProperties agentOperationProperties;

  public PoolFacade(
      PoolPrewarmService prewarmService,
      InstanceService instances,
      SlotDriverResolver driverResolver,
      PoolProperties properties,
      ObjectMapper mapper,
      AuditService auditService,
      PoolMetrics poolMetrics,
      ObjectFactory<PoolFacade> self) {
    this.prewarmService = prewarmService;
    this.instances = instances;
    this.driverResolver = driverResolver;
    this.properties = properties;
    this.mapper = mapper;
    this.auditService = auditService;
    this.poolMetrics = poolMetrics;
    this.self = self;
  }

  @PostConstruct
  @SuppressWarnings("PMD.UseConcurrentHashMap")
  void refreshPoolGauges() {
    metricsRefreshLock.lock();
    try {
      long nowNanos = System.nanoTime();
      if (nowNanos - lastMetricsRefreshNanos < TimeUnit.SECONDS.toNanos(1)) {
        return;
      }
      lastMetricsRefreshNanos = nowNanos;
      Map<PoolMeterKey, Long> counts = resourceCounts();
      Map<PoolMeterKey, Instant> oldestSince = new LinkedHashMap<>();
      for (PoolWaitProjection row : prewarmService.oldestWaits()) {
        if (row.getMinWaitSince() != null) {
          oldestSince.put(
              new PoolMeterKey(row.getInstanceName(), row.getState()), row.getMinWaitSince());
        }
      }
      metricsSnapshot = new MetricsSnapshot(Map.copyOf(counts), Map.copyOf(oldestSince));
      Map<PoolMetrics.PoolKey, Long> metricCounts = new LinkedHashMap<>();
      counts.forEach(
          (key, count) ->
              metricCounts.put(new PoolMetrics.PoolKey(key.instanceName(), key.state()), count));
      Map<PoolMetrics.PoolKey, Instant> metricOldestSince = new LinkedHashMap<>();
      oldestSince.forEach(
          (key, since) ->
              metricOldestSince.put(
                  new PoolMetrics.PoolKey(key.instanceName(), key.state()), since));
      List<String> poolInstances =
          instances.findInstances(POSTGRESQL).stream()
              .filter(this::isPoolEligible)
              .map(InstanceEntity::getName)
              .toList();
      poolMetrics.update(metricCounts, metricOldestSince, poolInstances);
    } finally {
      metricsRefreshLock.unlock();
    }
  }

  private record MetricsSnapshot(
      Map<PoolMeterKey, Long> counts, Map<PoolMeterKey, Instant> oldestSince) {}

  @SuppressWarnings("PMD.AvoidUsingVolatile")
  private volatile MetricsSnapshot metricsSnapshot = new MetricsSnapshot(Map.of(), Map.of());

  private long lastMetricsRefreshNanos;

  private record PoolMeterKey(String instanceName, PgPoolResourceState state) {}

  private record PoolWaitWarningKey(String instanceName, String state, Instant since) {}

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private Map<PoolMeterKey, Long> resourceCounts() {
    Map<PoolMeterKey, Long> counts = new LinkedHashMap<>();
    for (PoolCountProjection row : prewarmService.resourceCounts()) {
      counts.put(new PoolMeterKey(row.getInstanceName(), row.getState()), row.getResourceCount());
    }
    return counts;
  }

  private void warnOldestWaits() {
    if (properties.getOldestWaitWarn() == null || properties.getOldestWaitWarn().isNegative()) {
      return;
    }
    Instant now = Instant.now();
    Duration threshold = properties.getOldestWaitWarn();
    Duration rateLimit = threshold.isZero() ? Duration.ofSeconds(1) : threshold;
    Set<PoolWaitWarningKey> seen = new HashSet<>();
    for (Map.Entry<PoolMeterKey, Instant> entry : metricsSnapshot.oldestSince().entrySet()) {
      if (!isWaitingState(entry.getKey().state())) {
        continue;
      }
      PoolWaitWarningKey key =
          new PoolWaitWarningKey(
              entry.getKey().instanceName(), entry.getKey().state().name(), entry.getValue());
      seen.add(key);
      long ageSeconds = Math.max(0L, Duration.between(entry.getValue(), now).toSeconds());
      if (ageSeconds < threshold.toSeconds()) {
        oldestWaitWarnings.remove(key);
        continue;
      }
      Instant lastWarn = oldestWaitWarnings.get(key);
      if (lastWarn != null && Duration.between(lastWarn, now).compareTo(rateLimit) < 0) {
        continue;
      }
      oldestWaitWarnings.put(key, now);
      log.warn(
          "[pool-worker] oldest wait exceeded threshold, instanceName={}, state={},"
              + " oldestSeconds={}, thresholdSeconds={}",
          key.instanceName(),
          key.state(),
          ageSeconds,
          threshold.toSeconds());
    }
    oldestWaitWarnings.keySet().retainAll(seen);
  }

  private static boolean isWaitingState(PgPoolResourceState state) {
    return state == PgPoolResourceState.REVOKING
        || state == PgPoolResourceState.RECYCLING
        || state == PgPoolResourceState.PREPARING
        || state == PgPoolResourceState.DISCARDING;
  }

  public void requestPrewarm(String agentId) {
    Runnable enqueue = () -> pendingAgents.add(agentId);
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCommit() {
              enqueue.run();
            }
          });
    } else {
      enqueue.run();
    }
  }

  public void prewarmPendingAgents() {
    for (String agentId : List.copyOf(pendingAgents)) {
      if (!pendingAgents.remove(agentId)) {
        continue;
      }
      try {
        boolean requeue = false;
        for (InstanceEntity instance : prewarmService.eligibleInstances(agentId)) {
          prewarmInstance(instance.getName());
          requeue |=
              !Boolean.TRUE.equals(instance.isPoolPrewarmCompleted())
                  || prewarmService.hasWarmupDeficit(instance);
        }
        if (requeue) {
          pendingAgents.add(agentId);
        }
      } catch (RuntimeException e) {
        pendingAgents.add(agentId);
        log.warn(
            "[pool-prewarm] agent processing failed, requeued for next round, agentId={}, error={}",
            agentId,
            PoolPrewarmService.safeFailure(e));
      }
    }
  }

  public void prewarmInstance(String instanceName) {
    List<PgPoolResourceEntity> claimed = self.getObject().claimMissingInTransaction(instanceName);
    for (PgPoolResourceEntity row : claimed) {
      try {
        executePrewarmClaim(row, syntheticSpec(row));
      } catch (RuntimeException e) {
        log.warn(
            "[pool-prewarm] resource failed, resourceId={}, instanceName={}, attempt={},"
                + " error={}",
            row.getId(),
            row.getInstanceName(),
            row.getCurrentAttempt(),
            PoolPrewarmService.safeFailure(e));
      }
    }
  }

  public PgPoolResourceEntity prepareResource(
      String instanceName, String schemaSuffix, boolean createSchemaPrivilege) {
    PgPoolResourceEntity claim =
        self.getObject().claimOneInTransaction(instanceName, schemaSuffix, createSchemaPrivilege);
    executePrewarmClaim(claim, syntheticSpec(claim));
    return prewarmService.findById(claim.getId()).orElseThrow();
  }

  public void recordAcquire(String result) {
    poolMetrics.recordAcquire(result);
  }

  public boolean isServerPoolEnabled() {
    return properties.getEmpty().isEnabled();
  }

  public boolean isPoolEligible(InstanceEntity instance) {
    return prewarmService.isEligible(instance);
  }

  public boolean isReadyForAllocation(InstanceEntity instance) {
    return prewarmService.isReadyForAllocation(instance);
  }

  public List<PgPoolResourceEntity> findReady(
      String instanceName, String schemaSuffix, boolean createSchemaPrivilege) {
    return prewarmService.findReady(instanceName, schemaSuffix, createSchemaPrivilege);
  }

  @Transactional
  public SlotEntity claimReadyAndCreateSlot(
      AcquireRequest request,
      String owner,
      PlacementIdentity identity,
      PgPoolResourceEntity ready) {
    return claimReadyAndCreateSlot(request, owner, identity, ready, false, 0L);
  }

  @Transactional
  public SlotEntity claimReadyAndCreateSlot(
      AcquireRequest request,
      String owner,
      PlacementIdentity identity,
      PgPoolResourceEntity ready,
      boolean providerFallback,
      long startMillis) {
    InstanceEntity instance =
        instances
            .lockInstance(POSTGRESQL, ready.getInstanceName())
            .orElseThrow(
                () ->
                    new InternalErrorException(
                        SystemErrorCode.ILLEGAL_STATE,
                        "PG pool instance missing while claiming: " + ready.getInstanceName()));
    if (!instances.isCategoryEnabled(POSTGRESQL)) {
      throw new BadRequestException(
          SlotErrorCode.CATEGORY_DISABLED,
          "category postgresql is disabled while claiming a READY pool resource");
    }
    boolean eligible = prewarmService.isReadyForAllocation(instance);
    log.info(
        "[pool-claim] READY eligibility recheck, instanceName={}, agentId={}, eligible={}",
        instance.getName(),
        instance.getAgentId(),
        eligible);
    if (!eligible) {
      rejectExplicitPoolIfNotReady(request);
      return null;
    }
    if (ready.getSchemaName() == null
        || ready.getRoleName() == null
        || ready.getPassword() == null
        || ready.getConnectionJson() == null) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "READY pool resource has incomplete identity: " + ready.getId());
    }
    if (!instances.hasCapacityForOneLocked(POSTGRESQL, instance.getName())) {
      return null;
    }
    if (providerFallback && identity.tenantId() != null) {
      instances.reverifyProviderQuotaUnderLock(
          identity.tenantId(), POSTGRESQL, request.spec().version(), null);
    }
    if (!prewarmService.claimReady(ready.getId())) {
      return null;
    }
    PgPoolResourceEntity claimed =
        prewarmService
            .findById(ready.getId())
            .orElseThrow(
                () ->
                    new InternalErrorException(
                        SystemErrorCode.ILLEGAL_STATE,
                        "pool resource disappeared after claim: " + ready.getId()));
    claimed.setPrepareEndpoint(instance.getEndpoint());
    claimed.setPreparePoolEndpoint(instance.getPoolEndpoint());
    prewarmService.saveAndFlush(claimed);
    AcquireResult result = resultOf(claimed);
    boolean seeded = hasSeed(request);
    SlotEntity slot =
        slotServices
            .getObject()
            .createPooledSlot(
                request,
                owner,
                identity,
                instance,
                claimed,
                result,
                seeded ? SlotStatus.ALLOCATING : SlotStatus.ALLOCATED);
    slot.setProvider(providerFallback);
    slotServices.getObject().saveClaimedSlot(slot);
    slotServices.getObject().recordProviderFallback(slot, identity, providerFallback);
    if (!seeded) {
      slotServices.getObject().recordPooledAcquireSuccess(slot, startMillis, identity);
    }
    return slot;
  }

  @Transactional
  public ColdStartClaim claimColdStartAndCreatePlaceholder(
      AcquireRequest request,
      String owner,
      PlacementIdentity identity,
      InstanceEntity candidate,
      ShellSpec shell,
      boolean providerFallback) {
    InstanceEntity instance =
        instances
            .lockInstance(POSTGRESQL, candidate.getName())
            .orElseThrow(
                () ->
                    new InternalErrorException(
                        SystemErrorCode.ILLEGAL_STATE,
                        "PG pool instance missing while cold-starting: " + candidate.getName()));
    if (!instances.isCategoryEnabled(POSTGRESQL)) {
      throw new BadRequestException(
          SlotErrorCode.CATEGORY_DISABLED,
          "category postgresql is disabled while claiming a cold-start pool resource");
    }
    boolean eligible = prewarmService.isReadyForAllocation(instance);
    log.info(
        "[pool-claim] cold-start eligibility recheck, instanceName={}, agentId={}, eligible={}",
        instance.getName(),
        instance.getAgentId(),
        eligible);
    if (!eligible) {
      rejectExplicitPoolIfNotReady(request);
      return null;
    }
    if (!instances.hasCapacityForOneLocked(POSTGRESQL, instance.getName())) {
      return null;
    }
    if (providerFallback && identity.tenantId() != null) {
      instances.reverifyProviderQuotaUnderLock(
          identity.tenantId(), POSTGRESQL, request.spec().version(), null);
    }
    PgPoolResourceEntity resource =
        prewarmService.claimResource(
            instance, shell.suffix(), Boolean.TRUE.equals(shell.createSchemaPrivilege()), true);
    audit(resource, AuditEventRecord.OUTCOME_SUCCESS, "start", "cold_start");
    SlotEntity placeholder =
        slotServices
            .getObject()
            .createPooledPlaceholder(
                request, owner, identity, instance, resource, providerFallback);
    return new ColdStartClaim(
        resource, placeholder, false, NanoIdGenerator.next("req-"), instance.getAgentId());
  }

  @Transactional
  public ColdStartClaim claimGroupConversionAndCreatePlaceholder(
      AcquireRequest request,
      String owner,
      PlacementIdentity identity,
      InstanceEntity candidate,
      ShellSpec shell,
      boolean providerFallback) {
    InstanceEntity instance =
        instances
            .lockInstance(POSTGRESQL, candidate.getName())
            .orElseThrow(
                () ->
                    new InternalErrorException(
                        SystemErrorCode.ILLEGAL_STATE,
                        "PG pool instance missing while converting a group: "
                            + candidate.getName()));
    if (!instances.isCategoryEnabled(POSTGRESQL)) {
      throw new BadRequestException(
          SlotErrorCode.CATEGORY_DISABLED,
          "category postgresql is disabled while converting a pool group");
    }
    boolean eligible = prewarmService.isReadyForAllocation(instance);
    if (!eligible) {
      rejectExplicitPoolIfNotReady(request);
      return null;
    }
    if (!instances.hasCapacityForOneLocked(POSTGRESQL, instance.getName())) {
      return null;
    }
    if (providerFallback && identity.tenantId() != null) {
      instances.reverifyProviderQuotaUnderLock(
          identity.tenantId(), POSTGRESQL, request.spec().version(), null);
    }
    PgPoolResourceEntity resource =
        prewarmService.claimReadyForConversion(
            instance, shell.suffix(), Boolean.TRUE.equals(shell.createSchemaPrivilege()));
    if (resource == null) {
      return null;
    }
    audit(resource, AuditEventRecord.OUTCOME_SUCCESS, "start", "group_conversion");
    SlotEntity placeholder =
        slotServices
            .getObject()
            .createPooledPlaceholder(
                request, owner, identity, instance, resource, providerFallback);
    return new ColdStartClaim(
        resource, placeholder, true, NanoIdGenerator.next("req-"), instance.getAgentId());
  }

  public AcquireResult executeColdStartClaim(ColdStartClaim claim, SlotSpec requestSpec) {
    PgPoolResourceEntity resource = claim.resource();
    SlotDriver driver = driverResolver.resolve(POSTGRESQL, resource.getInstanceName());
    ShellRequest request =
        claim.conversion()
            ? shellRequest(
                resource, requestSpec, PoolAction.RECYCLE, claim.requestId(), claim.agentId())
            : shellRequest(resource, requestSpec, null, claim.requestId(), claim.agentId());
    long startedNanos = System.nanoTime();
    log.info(
        "[pool-acquire] preparation start, context={}",
        poolLogContext(request, PgPoolResourceState.PREPARING, 0L, "start", null));
    AcquireResult result =
        claim.conversion() ? driver.deprovisionPool(request) : driver.acquire(request);
    validateResult(resource, result);
    SeedPayload seed = seedPayload(requestSpec);
    if (seed != null) {
      driver.provision(seedRequest(resource, result, claim.requestId(), claim.agentId()), seed);
    }
    log.info(
        "[pool-acquire] preparation finished, context={}",
        poolLogContext(
            request,
            PgPoolResourceState.PREPARING,
            TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos),
            "success",
            null));
    return result;
  }

  @Transactional
  public SlotEntity completeColdStartClaim(
      ColdStartClaim claim,
      AcquireResult result,
      boolean seeded,
      long startMillis,
      PlacementIdentity identity) {
    SlotEntity slot =
        slotServices
            .getObject()
            .lockSlot(claim.slot().getSlotId())
            .orElseThrow(
                () ->
                    new InternalErrorException(
                        SystemErrorCode.ILLEGAL_STATE,
                        "cold-start placeholder missing: " + claim.slot().getSlotId()));
    InstanceEntity instance =
        instances
            .lockInstance(POSTGRESQL, claim.resource().getInstanceName())
            .orElseThrow(
                () ->
                    new InternalErrorException(
                        SystemErrorCode.ILLEGAL_STATE,
                        "PG pool instance missing while completing cold start: "
                            + claim.resource().getInstanceName()));
    PgPoolResourceEntity resource = lockResource(claim.resource().getId());
    if (resource.getState() == PgPoolResourceState.DISCARDING) {
      noteDiscardTombstoneHit(resource, Instant.now());
      slot.setStatus(SlotStatus.FAILED);
      slot.setPrevStatus(null);
      slot.setStateChangedAt(Instant.now());
      slotServices.getObject().saveClaimedSlot(slot);
      log.info(
          "[pool-acquire] cold-start result hit DISCARD tombstone, placeholder marked FAILED,"
              + " slotId={}, resourceId={}",
          slot.getSlotId(),
          resource.getId());
      return null;
    }
    if (slot.getStatus() != SlotStatus.ALLOCATING
        || !Objects.equals(slot.getPoolResourceId(), resource.getId())
        || !Objects.equals(slot.getPoolResourceGeneration(), resource.getGeneration())
        || resource.getState() != PgPoolResourceState.PREPARING
        || resource.getCurrentAttempt() != claim.resource().getCurrentAttempt()
        || !matches(resource, resource.getCurrentAttempt(), result)) {
      throw staleResult(resource.getId(), resource.getCurrentAttempt());
    }
    validateResult(resource, result);
    complete(resource, resource.getCurrentAttempt(), result.connection(), true, false, instance);
    AcquireResult delivered =
        new AcquireResult(
            result.credentials(),
            result.resourceName(),
            result.connection(),
            result.poolResourceId(),
            result.poolGeneration() + 1,
            result.poolAttempt());
    return slotServices
        .getObject()
        .completeColdStartPlaceholder(slot.getSlotId(), delivered, seeded, startMillis, identity);
  }

  @Transactional
  public void failColdStartClaim(ColdStartClaim claim, RuntimeException cause) {
    self.getObject()
        .failInTransaction(
            claim.resource().getId(),
            claim.resource().getCurrentAttempt(),
            PoolPrewarmService.safeFailure(cause));
  }

  @Transactional
  public RevokedLease beginRevoke(String slotId) {
    return beginRevoke(slotId, TriggerSource.SWEEPER, 0L);
  }

  @Transactional
  public RevokedLease beginRevoke(String slotId, TriggerSource triggerSource) {
    return beginRevoke(slotId, triggerSource, 0L);
  }

  @Transactional
  public RevokedLease beginRevoke(String slotId, TriggerSource triggerSource, long startMillis) {
    SlotEntity slot = slotServices.getObject().lockSlotOrThrow(slotId);
    PgPoolResourceEntity resource = prewarmService.lockById(slot.getPoolResourceId()).orElse(null);
    if (resource == null) {
      if (slot.getStatus() == SlotStatus.FAILED) {
        slotServices.getObject().deleteSlot(slotId);
        log.info(
            "[pool-release] failed tombstone slot deleted after pool resource discard, slotId={},"
                + " resourceId={}",
            slotId,
            slot.getPoolResourceId());
        return null;
      }
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "pool resource missing while beginning revoke: " + slot.getPoolResourceId());
    }
    boolean currentLease =
        Objects.equals(resource.getGeneration(), slot.getPoolResourceGeneration())
            && (resource.getState() == PgPoolResourceState.IN_USE
                || resource.getState() == PgPoolResourceState.PREPARING
                || resource.getState() == PgPoolResourceState.REVOKING);
    if (!currentLease) {
      slotServices.getObject().deleteSlot(slotId);
      log.info(
          "[pool-release] stale lease discarded without RPC, slotId={}, resourceId={},"
              + " generation={}, currentGeneration={}, state={}",
          slotId,
          resource.getId(),
          slot.getPoolResourceGeneration(),
          resource.getGeneration(),
          resource.getState());
      return null;
    }
    SlotStatus previous = slot.getStatus();
    if (resource.getPrepareEndpoint() == null) {
      resource.setPrepareEndpoint(slot.getPoolPrepareEndpoint());
    }
    if (resource.getPreparePoolEndpoint() == null) {
      resource.setPreparePoolEndpoint(slot.getPoolPreparePoolEndpoint());
    }
    slot.setStatus(SlotStatus.RELEASING);
    slot.setPrevStatus(previous);
    slot.setStateChangedAt(Instant.now());
    resource.setCurrentAttempt(resource.getCurrentAttempt() + 1);
    resource.setAttemptStartedAt(Instant.now());
    resource.setDisablePending(false);
    resource.setState(PgPoolResourceState.REVOKING);
    resource.setUpdatedAt(Instant.now());
    slotServices.getObject().saveClaimedSlot(slot);
    prewarmService.saveAndFlush(resource);
    return new RevokedLease(
        slot, resource.getGeneration(), resource.getCurrentAttempt(), triggerSource, startMillis);
  }

  public void revokeLease(RevokedLease lease) {
    revokeLease(lease, true);
  }

  public void revokeLease(RevokedLease lease, boolean deleteSlotOnSuccess) {
    if (lease == null) {
      return;
    }
    try {
      slotServices.getObject().driverPoolDeprovision(lease.slot(), lease.attempt());
      self.getObject().finalizeRevoke(lease, deleteSlotOnSuccess);
    } catch (RuntimeException e) {
      self.getObject().markFailed(lease, e);
      throw e;
    }
  }

  @Transactional
  public boolean finalizeRevoke(RevokedLease lease, boolean deleteSlot) {
    long finalizeStarted = System.nanoTime();
    SlotEntity slot = slotServices.getObject().lockSlot(lease.slot().getSlotId()).orElse(null);
    InstanceEntity instance =
        instances
            .findInstance(POSTGRESQL, lease.slot().getInstanceName())
            .orElseThrow(
                () ->
                    new InternalErrorException(
                        SystemErrorCode.ILLEGAL_STATE,
                        "PG pool instance missing while finalizing revoke: "
                            + lease.slot().getInstanceName()));
    boolean discard = !prewarmService.isEligible(instance);
    boolean applied =
        prewarmService.completeRevoke(
            lease.slot().getPoolResourceId(),
            lease.generation(),
            lease.attempt(),
            Instant.now(),
            discard);
    if (!applied) {
      log.info(
          "[pool-release] stale finalize ignored, slotId={}, resourceId={}, generation={},"
              + " attempt={}",
          lease.slot().getSlotId(),
          lease.slot().getPoolResourceId(),
          lease.generation(),
          lease.attempt());
      return false;
    }
    if (discard) {
      PgPoolResourceEntity row =
          prewarmService.findById(lease.slot().getPoolResourceId()).orElseThrow();
      audit(
          row,
          AuditEventType.POOL_DISCARD,
          AuditEventRecord.OUTCOME_SUCCESS,
          "start",
          "pool_closed_after_release",
          "system",
          TriggerSource.SWEEPER);
    } else {
      ensureRecycleIdentity(lease.slot().getPoolResourceId());
    }
    if (slot != null && deleteSlot) {
      slotServices.getObject().deleteSlot(slot.getSlotId());
      slotServices
          .getObject()
          .recordPoolRelease(
              slot,
              AuditEventRecord.OUTCOME_SUCCESS,
              null,
              lease.triggerSource(),
              lease.startMillis(),
              lease.attempt());
    }
    log.info(
        "[pool-release] lease revoked, slotId={}, resourceId={}, generation={}, attempt={}, totalMs={}",
        lease.slot().getSlotId(),
        lease.slot().getPoolResourceId(),
        lease.generation(),
        lease.attempt(),
        TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - finalizeStarted));
    return true;
  }

  @Transactional
  public void markFailed(RevokedLease lease, RuntimeException cause) {
    markFailed(lease, PoolPrewarmService.safeFailure(cause), false);
  }

  @Transactional
  public void markRevokeFailed(RevokedLease lease, String safeReason) {
    markFailed(lease, safeReason, true);
  }

  private void markFailed(RevokedLease lease, String safeReason, boolean alwaysFailed) {
    SlotEntity slot = slotServices.getObject().lockSlot(lease.slot().getSlotId()).orElse(null);
    boolean applied =
        prewarmService.failRevoke(
            lease.slot().getPoolResourceId(),
            lease.generation(),
            lease.attempt(),
            safeReason,
            Instant.now());
    if (!applied) {
      log.info(
          "[pool-release] stale failure ignored, slotId={}, resourceId={}, generation={},"
              + " attempt={}",
          lease.slot().getSlotId(),
          lease.slot().getPoolResourceId(),
          lease.generation(),
          lease.attempt());
      return;
    }
    if (slot != null) {
      boolean retainAllocating = !alwaysFailed && slot.getPrevStatus() == SlotStatus.ALLOCATING;
      slot.setStatus(retainAllocating ? SlotStatus.ALLOCATING : SlotStatus.FAILED);
      slot.setPrevStatus(null);
      slot.setStateChangedAt(Instant.now());
      slotServices.getObject().saveClaimedSlot(slot);
      slotServices
          .getObject()
          .recordPoolRelease(
              slot,
              AuditEventRecord.OUTCOME_FAILURE,
              safeReason,
              lease.triggerSource(),
              lease.startMillis(),
              lease.attempt());
    }
    log.warn(
        "[pool-release] revoke failed, slotId={}, resourceId={}, generation={}, attempt={},"
            + " reason={}",
        lease.slot().getSlotId(),
        lease.slot().getPoolResourceId(),
        lease.generation(),
        lease.attempt(),
        safeReason);
  }

  public long attemptOf(String resourceId) {
    return prewarmService.requireAttempt(resourceId);
  }

  private static AcquireResult resultOf(PgPoolResourceEntity resource) {
    return new AcquireResult(
        new com.wxcount.kailash.sdk.dto.SlotCredentials(
            resource.getRoleName(), resource.getPassword(), null),
        resource.getSchemaName(),
        resource.getConnectionJson(),
        resource.getId(),
        resource.getGeneration(),
        (long) resource.getCurrentAttempt());
  }

  private static boolean hasSeed(AcquireRequest request) {
    return request.spec().seed() != null && !request.spec().seed().isEmpty();
  }

  private static void rejectExplicitPoolIfNotReady(AcquireRequest request) {
    if (request.spec() != null
        && request.spec().pool() != null
        && Boolean.TRUE.equals(request.spec().pool().empty())) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID, "pool.empty=true 无法交付：实例预热尚未完成");
    }
  }

  public record RevokedLease(
      SlotEntity slot,
      long generation,
      long attempt,
      TriggerSource triggerSource,
      long startMillis) {}

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  public List<PgPoolInstanceView> listPgPoolResources() {
    AuthContext.CurrentUser current = AuthContext.get();
    Authz.requireRoot(current, "postgresql pool admin");
    Map<PoolMeterKey, Long> counts = resourceCounts();
    Map<PoolMeterKey, Instant> oldestSince = new LinkedHashMap<>();
    for (PoolWaitProjection row : prewarmService.oldestWaits()) {
      if (row.getMinWaitSince() != null) {
        oldestSince.put(
            new PoolMeterKey(row.getInstanceName(), row.getState()), row.getMinWaitSince());
      }
    }
    List<PgPoolInstanceView> result = new ArrayList<>();
    for (InstanceEntity instance : instances.findInstances(POSTGRESQL)) {
      result.add(poolInstanceView(instance, counts, oldestSince));
    }
    return result;
  }

  private PgPoolInstanceView poolInstanceView(
      InstanceEntity instance,
      Map<PoolMeterKey, Long> counts,
      Map<PoolMeterKey, Instant> oldestSince) {
    return new PgPoolInstanceView(
        instance.getName(),
        instance.getCapacity(),
        instance.getPoolCapacity(),
        stateCountsFor(instance, counts),
        oldestWaitFor(instance, oldestSince),
        latestErrorFor(instance));
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private Map<String, Long> stateCountsFor(
      InstanceEntity instance, Map<PoolMeterKey, Long> counts) {
    Map<String, Long> stateCounts = new LinkedHashMap<>();
    for (Map.Entry<PoolMeterKey, Long> entry : counts.entrySet()) {
      if (entry.getKey().instanceName().equals(instance.getName())) {
        stateCounts.put(entry.getKey().state().name(), entry.getValue());
      }
    }
    return Map.copyOf(stateCounts);
  }

  private Double oldestWaitFor(InstanceEntity instance, Map<PoolMeterKey, Instant> oldestSince) {
    Double oldestSeconds = null;
    Instant now = Instant.now();
    for (Map.Entry<PoolMeterKey, Instant> entry : oldestSince.entrySet()) {
      PoolMeterKey key = entry.getKey();
      if (key.instanceName().equals(instance.getName()) && isWaitingState(key.state())) {
        double seconds = Math.max(0L, Duration.between(entry.getValue(), now).toMillis()) / 1000.0;
        oldestSeconds = oldestSeconds == null ? seconds : Math.max(oldestSeconds, seconds);
      }
    }
    return oldestSeconds;
  }

  private String latestErrorFor(InstanceEntity instance) {
    String lastError = null;
    Instant latestErrorUpdate = null;
    for (PgPoolResourceEntity row : prewarmService.findByInstanceName(instance.getName())) {
      if (row.getLastError() != null
          && (latestErrorUpdate == null
              || row.getUpdatedAt() != null && row.getUpdatedAt().isAfter(latestErrorUpdate))) {
        lastError = row.getLastError();
        latestErrorUpdate = row.getUpdatedAt();
      }
    }
    return lastError;
  }

  public void discardAsAdmin(String resourceId) {
    AuthContext.CurrentUser current = AuthContext.get();
    Authz.requireRoot(current, "postgresql pool discard");
    self.getObject().discardAsAdminInTransaction(resourceId, current.username());
  }

  @Transactional
  public void discardAsAdminInTransaction(String resourceId, String operator) {
    discard(resourceId, operator, TriggerSource.API);
  }

  public record ColdStartClaim(
      PgPoolResourceEntity resource,
      SlotEntity slot,
      boolean conversion,
      String requestId,
      String agentId) {
    public ColdStartClaim(PgPoolResourceEntity resource, SlotEntity slot) {
      this(resource, slot, false, null, null);
    }

    public ColdStartClaim(PgPoolResourceEntity resource, SlotEntity slot, boolean conversion) {
      this(resource, slot, conversion, null, null);
    }
  }

  public record ColdStartRequired(
      List<InstanceEntity> candidates, ShellSpec shell, boolean providerFallback) {
    public ColdStartRequired {
      candidates = List.copyOf(candidates);
    }
  }

  public void onAcquireResult(String resourceId, long attempt, String resultJson) {
    AcquireResult result = readResult(resourceId, attempt, resultJson);
    Optional<SlotEntity> placeholder =
        slotServices.getObject().findColdStartPlaceholder(resourceId);
    if (placeholder.isPresent()) {
      self.getObject()
          .completeLateColdStartInTransaction(
              resourceId, attempt, result, placeholder.get().getSlotId());
      return;
    }
    self.getObject().completeInTransaction(resourceId, attempt, result);
  }

  @Transactional
  public void completeLateColdStartInTransaction(
      String resourceId, long attempt, AcquireResult result, String slotId) {
    SlotEntity slot =
        slotServices
            .getObject()
            .lockSlot(slotId)
            .orElseThrow(
                () ->
                    new InternalErrorException(
                        SystemErrorCode.ILLEGAL_STATE,
                        "cold-start placeholder missing for late result: " + slotId));
    InstanceEntity instance =
        instances
            .lockInstance(POSTGRESQL, slot.getInstanceName())
            .orElseThrow(
                () ->
                    new InternalErrorException(
                        SystemErrorCode.ILLEGAL_STATE,
                        "PG pool instance missing for late cold-start result: "
                            + slot.getInstanceName()));
    PgPoolResourceEntity resource = lockResource(resourceId);
    if (resource.getState() == PgPoolResourceState.DISCARDING) {
      noteDiscardTombstoneHit(resource, Instant.now());
      slot.setStatus(SlotStatus.FAILED);
      slot.setPrevStatus(null);
      slot.setStateChangedAt(Instant.now());
      slotServices.getObject().saveClaimedSlot(slot);
      log.info(
          "[pool-acquire] late cold-start result hit DISCARD tombstone, slotId={}, resourceId={}",
          slotId,
          resourceId);
      return;
    }
    if (slot.getStatus() != SlotStatus.ALLOCATING
        || !Objects.equals(slot.getPoolResourceId(), resourceId)
        || !Objects.equals(slot.getPoolResourceGeneration(), resource.getGeneration())
        || resource.getCurrentAttempt() != attempt
        || resource.getState() != PgPoolResourceState.PREPARING
        || !matches(resource, attempt, result)) {
      slot.setStatus(SlotStatus.FAILED);
      slot.setPrevStatus(null);
      slot.setStateChangedAt(Instant.now());
      slotServices.getObject().saveClaimedSlot(slot);
      log.info(
          "[pool-acquire] stale late cold-start result closed placeholder, slotId={},"
              + " resourceId={}, attempt={}, currentAttempt={}, state={}",
          slotId,
          resourceId,
          attempt,
          resource.getCurrentAttempt(),
          resource.getState());
      return;
    }
    validateResult(resource, result);
    Instant now = Instant.now();
    resource.setState(PgPoolResourceState.RECYCLING);
    resource.setAttemptStartedAt(null);
    resource.setNextRetryAt(null);
    resource.setUpdatedAt(now);
    prewarmService.saveAndFlush(resource);
    slot.setStatus(SlotStatus.FAILED);
    slot.setPrevStatus(null);
    slot.setStateChangedAt(now);
    slotServices.getObject().saveClaimedSlot(slot);
    audit(
        resource,
        AuditEventType.POOL_RECYCLE,
        AuditEventRecord.OUTCOME_SUCCESS,
        "late_acquire",
        "cold-start result arrived after cancellation");
    log.info(
        "[pool-acquire] late cold-start result rejected for delivery, slotId={}, resourceId={},"
            + " instanceName={}",
        slotId,
        resourceId,
        instance.getName());
  }

  @Transactional
  public void rejectLateColdStartPlaceholder(
      String resourceId, long attempt, String slotId, String reason) {
    SlotEntity slot = slotServices.getObject().lockSlot(slotId).orElseThrow();
    InstanceEntity instance =
        instances
            .lockInstance(POSTGRESQL, slot.getInstanceName())
            .orElseThrow(
                () ->
                    new InternalErrorException(
                        SystemErrorCode.ILLEGAL_STATE,
                        "PG pool instance missing for late cold-start rejection: "
                            + slot.getInstanceName()));
    PgPoolResourceEntity resource = lockResource(resourceId);
    if (resource.getState() == PgPoolResourceState.DISCARDING) {
      noteDiscardTombstoneHit(resource, Instant.now());
    } else if (resource.getState() == PgPoolResourceState.PREPARING
        && resource.getCurrentAttempt() == attempt
        && Objects.equals(slot.getPoolResourceId(), resourceId)
        && Objects.equals(slot.getPoolResourceGeneration(), resource.getGeneration())) {
      resource.setState(PgPoolResourceState.RECYCLING);
      resource.setAttemptStartedAt(null);
      resource.setNextRetryAt(null);
      resource.setUpdatedAt(Instant.now());
      prewarmService.saveAndFlush(resource);
    }
    slot.setStatus(SlotStatus.FAILED);
    slot.setPrevStatus(null);
    slot.setStateChangedAt(Instant.now());
    slotServices.getObject().saveClaimedSlot(slot);
    audit(
        resource,
        AuditEventType.POOL_RECYCLE,
        AuditEventRecord.OUTCOME_SUCCESS,
        "late_acquire",
        reason);
    log.info(
        "[pool-acquire] late cold-start placeholder rejected, slotId={}, resourceId={},"
            + " instanceName={}, reason={}",
        slotId,
        resourceId,
        instance.getName(),
        reason);
  }

  public void onPrepareFailed(String resourceId, long attempt, String safeReason) {
    self.getObject().failInTransaction(resourceId, attempt, safeReason);
  }

  @Override
  public void onLatePrepareResult(
      String resourceId, long attempt, boolean succeeded, String resultJson) {
    Optional<SlotEntity> placeholder =
        slotServices.getObject().findColdStartPlaceholder(resourceId);
    if (placeholder.isPresent()) {
      if (succeeded) {
        try {
          onAcquireResult(resourceId, attempt, resultJson);
          return;
        } catch (InvalidPoolAcquireResultException e) {
          self.getObject()
              .rejectLateColdStartPlaceholder(
                  resourceId,
                  attempt,
                  placeholder.get().getSlotId(),
                  "invalid late ACQUIRE result");
          return;
        } catch (RuntimeException e) {
          self.getObject()
              .rejectLateColdStartPlaceholder(
                  resourceId,
                  attempt,
                  placeholder.get().getSlotId(),
                  PoolPrewarmService.safeFailure(e));
          return;
        }
      }
      self.getObject()
          .rejectLateColdStartPlaceholder(
              resourceId, attempt, placeholder.get().getSlotId(), "late ACQUIRE failure");
      return;
    }
    if (self.getObject().reopenDiscardTombstoneForLateAcquire(resourceId, attempt)) {
      return;
    }
    if (!succeeded) {
      onPrepareFailed(resourceId, attempt, "late ACQUIRE failure");
      return;
    }
    try {
      onAcquireResult(resourceId, attempt, resultJson);
    } catch (InvalidPoolAcquireResultException e) {
      onPrepareFailed(resourceId, attempt, "invalid late ACQUIRE result");
    } catch (RuntimeException e) {
      String reason = PoolPrewarmService.safeFailure(e);
      log.warn(
          "[pool-prewarm] late ACQUIRE write-back infrastructure failure, resourceId={},"
              + " attempt={}, error={}",
          resourceId,
          attempt,
          reason);
      onPrepareFailed(resourceId, attempt, reason);
    }
  }

  @Transactional
  public void recycleReadyForAddressChange(
      String category, String instanceName, String previousEndpoint, String previousPoolEndpoint) {
    if (!POSTGRESQL.equals(category)) {
      return;
    }
    InstanceEntity instance =
        instances
            .lockInstance(category, instanceName)
            .orElseThrow(
                () ->
                    new InternalErrorException(
                        SystemErrorCode.ILLEGAL_STATE,
                        "instance missing while recycling pool resources: " + instanceName));
    int recycled =
        prewarmService.recycleForAddressChange(instance, previousEndpoint, previousPoolEndpoint);
    if (recycled > 0) {
      log.info(
          "[pool-prewarm] address changed, READY/PREPARING moved to RECYCLING and DISABLED"
              + " cleanup addresses refreshed, instanceName={}, count={}",
          instanceName,
          recycled);
    }
  }

  public void poolMaintenance() {
    for (InstanceEntity instance : instances.findInstances(POSTGRESQL)) {
      if (prewarmService.isEligible(instance)) {
        self.getObject().enableDisabled(instance.getName());
      } else {
        self.getObject().disableReady(instance.getName());
      }
    }
    self.getObject().markUnrecoverableIfNeeded();
    self.getObject().purgeDiscardTombstones();
    refreshPoolGauges();
    warnOldestWaits();
    for (InstanceEntity instance : instances.findInstances(POSTGRESQL)) {
      if (instance.getPoolCapacity() == null) {
        continue;
      }
      int excess =
          Math.toIntExact(
              Math.max(
                  0L,
                  prewarmService.capacityCount(instance.getName()) - instance.getPoolCapacity()));
      if (excess > 0) {
        self.getObject().shrinkReady(instance.getName(), excess);
      }
    }
    refreshPoolGauges();
  }

  public List<PoolWorkItem> workerCandidates() {
    Instant now = Instant.now();
    refreshPoolGauges();
    return prewarmService
        .workerCandidates(now, now.minus(properties.getWorker().getClaimLease()))
        .stream()
        .map(
            item ->
                new PoolWorkItem(
                    item.resourceId(), item.instanceName(), item.state(), item.orphan()))
        .toList();
  }

  public record PoolWorkItem(
      String resourceId, String instanceName, PgPoolResourceState state, boolean orphan) {}

  public boolean processWorkerCandidate(String resourceId) {
    if (!inFlightWorkers.add(resourceId)) {
      return false;
    }
    boolean reserved = false;
    String instanceName = null;
    try {
      PgPoolResourceEntity candidate = prewarmService.findById(resourceId).orElse(null);
      if (candidate == null) {
        return false;
      }
      instanceName = candidate.getInstanceName();
      InstanceEntity instance = instances.findInstance(POSTGRESQL, instanceName).orElse(null);
      if (instance == null) {
        return false;
      }

      int workerLimit =
          instance.getPgWorkerPoolSize() != null
              ? instance.getPgWorkerPoolSize()
              : instance.getPgPoolSize() == null ? 0 : Math.max(0, instance.getPgPoolSize() - 2);
      workerReservationLock.lock();
      try {
        AtomicInteger count =
            inFlightByInstance.computeIfAbsent(
                candidate.getInstanceName(), ignored -> new AtomicInteger());
        if (count.get() >= workerLimit) {
          return false;
        }
        count.incrementAndGet();
        reserved = true;
      } finally {
        workerReservationLock.unlock();
      }
      return processWorkerCandidateReserved(resourceId, candidate);
    } finally {
      if (reserved) {
        workerReservationLock.lock();
        try {
          AtomicInteger count = inFlightByInstance.get(instanceName);
          if (count != null) {
            count.decrementAndGet();
          }
        } finally {
          workerReservationLock.unlock();
        }
      }
      inFlightWorkers.remove(resourceId);
    }
  }

  private boolean processWorkerCandidateReserved(
      String resourceId, PgPoolResourceEntity candidate) {
    if (candidate.getState() == PgPoolResourceState.IN_USE) {
      return processOrphanInUse(resourceId);
    }
    Instant now = Instant.now();
    Instant cutoff = now.minus(properties.getWorker().getClaimLease());
    PgPoolResourceEntity claim =
        candidate.getState() == PgPoolResourceState.REVOKING
            ? (candidate.isDisablePending()
                ? self.getObject().claimRevokingInTransaction(resourceId, now, cutoff)
                : self.getObject().claimOrphanRevokingInTransaction(resourceId, now, cutoff))
            : self.getObject().claimWorkerInTransaction(resourceId, now, cutoff);
    if (claim == null) {
      log.info(
          "[pool-worker] claim skipped, resourceId={}, state={}, attempt={}",
          resourceId,
          candidate.getState(),
          candidate.getCurrentAttempt());
      return false;
    }
    PgPoolResourceState claimedState = claim.getState();
    String action = claimedState.name();
    Timer.Sample sample = poolMetrics.startRecycleTimer();
    long startedNanos = System.nanoTime();
    String outcome = "failure";
    ShellRequest request = null;
    try {
      request =
          workerRequest(claim, NanoIdGenerator.next("req-"), agentId(claim.getInstanceName()));
      log.info(
          "[pool-worker] action start, context={}",
          poolLogContext(request, claimedState, 0L, "start", null));
      AcquireResult result =
          driverResolver.resolve(POSTGRESQL, claim.getInstanceName()).deprovisionPool(request);
      if (claimedState == PgPoolResourceState.RECYCLING
          || claimedState == PgPoolResourceState.PREPARING) {
        validateRecycleResult(claim, result);
        self.getObject()
            .recycleCompletion(
                claim.getId(),
                claim.getCurrentAttempt(),
                mapper.writeValueAsString(result.connection()),
                properties.getEmpty().isEnabled());
      } else if (claimedState == PgPoolResourceState.DISCARDING) {
        self.getObject().discardCompletion(claim);
      } else if (claimedState == PgPoolResourceState.REVOKING) {
        if (claim.isDisablePending()) {
          self.getObject().completeDisabledRevoke(claim);
        } else {
          self.getObject()
              .completeOrphanRevoke(
                  claim.getId(),
                  claim.getGeneration(),
                  claim.getCurrentAttempt(),
                  claim.getReleasedAt());
        }
      } else {
        throw new InternalErrorException(
            SystemErrorCode.ILLEGAL_STATE, "worker claimed unsupported state: " + claimedState);
      }
      outcome = "success";
      return true;
    } catch (RuntimeException e) {
      self.getObject()
          .failWorkerInTransaction(
              claim.getId(), claim.getCurrentAttempt(), PoolPrewarmService.safeFailure(e));
      log.warn(
          "[pool-worker] action failed, resourceId={}, instanceName={}, attempt={}, state={},"
              + " action={}, reason={}",
          claim.getId(),
          claim.getInstanceName(),
          claim.getCurrentAttempt(),
          claimedState,
          action,
          PoolPrewarmService.safeFailure(e));
      return true;
    } finally {
      if (request != null) {
        log.info(
            "[pool-worker] action finished, context={}",
            poolLogContext(
                request,
                claimedState,
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos),
                outcome,
                null));
      }
      if (claimedState == PgPoolResourceState.RECYCLING) {
        poolMetrics.recordRecycle(sample, claim.getInstanceName(), outcome);
      }
      refreshPoolGauges();
    }
  }

  @Transactional
  public PgPoolResourceEntity claimWorkerInTransaction(
      String resourceId, Instant now, Instant leaseCutoff) {
    return prewarmService.claimWorker(resourceId, now, leaseCutoff).orElse(null);
  }

  @Transactional
  public PgPoolResourceEntity claimRevokingInTransaction(
      String resourceId, Instant now, Instant leaseCutoff) {
    return prewarmService.claimRevoking(resourceId, now, leaseCutoff).orElse(null);
  }

  @Transactional
  public PgPoolResourceEntity claimOrphanRevokingInTransaction(
      String resourceId, Instant now, Instant leaseCutoff) {
    return prewarmService.claimOrphanRevoking(resourceId, now, leaseCutoff).orElse(null);
  }

  @Transactional
  public boolean claimOrphanInUseInTransaction(String resourceId, Instant now) {
    return prewarmService.claimOrphanInUse(resourceId, now);
  }

  private boolean processOrphanInUse(String resourceId) {
    Instant now = Instant.now();
    if (!self.getObject().claimOrphanInUseInTransaction(resourceId, now)) {
      return false;
    }
    PgPoolResourceEntity claim = prewarmService.findById(resourceId).orElseThrow();
    long startedNanos = System.nanoTime();
    ShellRequest request =
        workerRequest(claim, NanoIdGenerator.next("req-"), agentId(claim.getInstanceName()));
    log.info(
        "[pool-worker] orphan revoke start, context={}",
        poolLogContext(request, PgPoolResourceState.REVOKING, 0L, "start", null));
    try {
      driverResolver.resolve(POSTGRESQL, claim.getInstanceName()).deprovisionPool(request);
      self.getObject()
          .completeOrphanRevoke(
              claim.getId(), claim.getGeneration(), claim.getCurrentAttempt(), now);
      log.info(
          "[pool-worker] orphan revoke finished, context={}",
          poolLogContext(
              request,
              PgPoolResourceState.REVOKING,
              TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos),
              "success",
              null));
      return true;
    } catch (RuntimeException e) {
      self.getObject()
          .failWorkerInTransaction(
              claim.getId(), claim.getCurrentAttempt(), PoolPrewarmService.safeFailure(e));
      log.warn(
          "[pool-worker] orphan revoke failed, resourceId={}, attempt={}, reason={}",
          resourceId,
          claim.getCurrentAttempt(),
          PoolPrewarmService.safeFailure(e));
      return true;
    }
  }

  @Transactional
  public void completeOrphanRevoke(
      String resourceId, long generation, long attempt, Instant releasedAt) {
    PgPoolResourceEntity before = prewarmService.findById(resourceId).orElseThrow();
    InstanceEntity instance =
        instances
            .findInstance(POSTGRESQL, before.getInstanceName())
            .orElseThrow(
                () ->
                    new InternalErrorException(
                        SystemErrorCode.ILLEGAL_STATE,
                        "PG pool instance missing while completing orphan revoke: "
                            + before.getInstanceName()));
    boolean discard = !prewarmService.isEligible(instance);
    if (!prewarmService.completeRevoke(resourceId, generation, attempt, releasedAt, discard)) {
      throw staleResult(resourceId, attempt);
    }
    if (discard) {
      audit(
          prewarmService.findById(resourceId).orElseThrow(),
          AuditEventType.POOL_DISCARD,
          AuditEventRecord.OUTCOME_SUCCESS,
          "start",
          "pool_closed_after_orphan_revoke",
          "system",
          TriggerSource.SWEEPER);
    } else {
      ensureRecycleIdentity(resourceId);
    }
  }

  private void ensureRecycleIdentity(String resourceId) {
    PgPoolResourceEntity row = prewarmService.findById(resourceId).orElseThrow();
    prewarmService.ensureNextIdentity(row);
  }

  @Transactional
  public void completeDisabledRevoke(PgPoolResourceEntity claim) {
    if (!prewarmService.completeDisabledRevoke(
        claim.getId(), claim.getCurrentAttempt(), Instant.now())) {
      throw staleResult(claim.getId(), claim.getCurrentAttempt());
    }
  }

  @Transactional
  public void recycleCompletion(
      String resourceId, long attempt, String connectionJson, boolean poolEnabled) {
    PgPoolResourceEntity preview = prewarmService.findById(resourceId).orElseThrow();
    InstanceEntity instance =
        instances
            .findInstance(POSTGRESQL, preview.getInstanceName())
            .orElseThrow(
                () ->
                    new InternalErrorException(
                        SystemErrorCode.ILLEGAL_STATE,
                        "PG pool instance missing while completing recycle: "
                            + preview.getInstanceName()));
    PgPoolResourceEntity row = lockResource(resourceId);
    boolean preparingRecovery = row.getState() == PgPoolResourceState.PREPARING;
    if ((row.getState() != PgPoolResourceState.RECYCLING && !preparingRecovery)
        || row.getCurrentAttempt() != attempt
        || connectionJson == null
        || connectionJson.isBlank()) {
      throw staleResult(resourceId, attempt);
    }
    boolean ready = poolEnabled && prewarmService.isEligible(instance);
    long started = System.nanoTime();
    Instant releasedAt = applyRecycleCompletion(row, instance, connectionJson, ready);
    prewarmService.saveAndFlush(row);
    audit(
        row, AuditEventType.POOL_RECYCLE, AuditEventRecord.OUTCOME_SUCCESS, "complete", "recycle");
    if (!ready) {
      audit(
          row,
          AuditEventType.POOL_DISCARD,
          AuditEventRecord.OUTCOME_SUCCESS,
          "start",
          "pool_closed_after_recycle",
          "system",
          TriggerSource.SWEEPER);
    }
    if (row.getState() == PgPoolResourceState.READY && releasedAt != null) {
      recordReleaseToReadyAfterCommit(row.getInstanceName(), secondsSince(releasedAt));
    }
    log.info(
        "[pool-worker] recycle completed, resourceId={}, instanceName={}, generation={},"
            + " attempt={}, state={}, durationMs={}",
        resourceId,
        row.getInstanceName(),
        row.getGeneration(),
        attempt,
        row.getState(),
        TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started));
  }

  private Instant applyRecycleCompletion(
      PgPoolResourceEntity row, InstanceEntity instance, String connectionJson, boolean ready) {
    row.setSchemaName(row.getNextSchemaName());
    row.setRoleName(row.getNextRoleName());
    row.setPassword(row.getNextPassword());
    row.setConnectionJson(mapper.readValue(connectionJson, ResourceConnection.class));
    row.setNextSchemaName(null);
    row.setNextRoleName(null);
    row.setNextPassword(null);
    row.setGeneration(row.getGeneration() + 1);
    row.setPrepareEndpoint(null);
    row.setPreparePoolEndpoint(null);
    row.setState(ready ? PgPoolResourceState.READY : PgPoolResourceState.DISCARDING);
    if (!ready) {
      row.setPrepareEndpoint(instance.getEndpoint());
      row.setPreparePoolEndpoint(instance.getPoolEndpoint());
      row.setDiscardedAt(Instant.now());
      row.setCleanupConfirmedAt(null);
    }
    row.setLastError(null);
    row.setErrorSince(null);
    row.setConsecutiveFailures(0);
    row.setUnrecoverableNotified(false);
    row.setNextRetryAt(null);
    row.setAttemptStartedAt(null);
    row.setUpdatedAt(Instant.now());
    Instant releasedAt = row.getReleasedAt();
    row.setReleasedAt(null);
    return releasedAt;
  }

  private static double secondsSince(Instant since) {
    return since == null
        ? 0.0
        : Math.max(0L, Duration.between(since, Instant.now()).toMillis()) / 1000.0;
  }

  private void recordReleaseToReadyAfterCommit(String instanceName, double seconds) {
    Runnable record =
        () -> {
          try {
            poolMetrics.recordReleaseToReady(instanceName, seconds);
          } catch (RuntimeException e) {
            log.warn(
                "[pool-worker] release-to-ready metric record failed, instanceName={}, seconds={}",
                instanceName,
                seconds,
                e);
          }
        };
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCommit() {
              record.run();
            }
          });
    } else {
      record.run();
    }
  }

  @Transactional
  public void discard(String resourceId) {
    discard(resourceId, "system", TriggerSource.SWEEPER);
  }

  private void discard(String resourceId, String operator, TriggerSource triggerSource) {
    PgPoolResourceEntity candidate =
        prewarmService
            .findById(resourceId)
            .orElseThrow(
                () ->
                    new NotFoundException(
                        SlotErrorCode.POOL_RESOURCE_NOT_FOUND,
                        "pool resource not found: " + resourceId));
    requireInstance(candidate.getInstanceName());
    PgPoolResourceEntity row = lockResource(resourceId);
    if (prewarmService.hasActiveReference(resourceId)) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "cannot discard a pool resource with active slots: " + resourceId);
    }
    row.setState(PgPoolResourceState.DISCARDING);
    row.setDisablePending(false);
    row.setCurrentAttempt(row.getCurrentAttempt() + 1);
    row.setDiscardedAt(Instant.now());
    row.setCleanupConfirmedAt(null);
    row.setAttemptStartedAt(null);
    row.setNextRetryAt(null);
    row.setUpdatedAt(Instant.now());
    prewarmService.saveAndFlush(row);
    audit(
        row,
        AuditEventType.POOL_DISCARD,
        AuditEventRecord.OUTCOME_SUCCESS,
        "start",
        "discard",
        operator,
        triggerSource);
  }

  @Transactional
  public void discardCompletion(PgPoolResourceEntity claim) {
    PgPoolResourceEntity row = lockResource(claim.getId());
    if (row.getState() != PgPoolResourceState.DISCARDING
        || row.getCurrentAttempt() != claim.getCurrentAttempt()) {
      throw staleResult(claim.getId(), claim.getCurrentAttempt());
    }
    Instant now = Instant.now();
    row.setCleanupConfirmedAt(now);
    row.setPrepareEndpoint(null);
    row.setPreparePoolEndpoint(null);
    row.setLastError(null);
    row.setErrorSince(null);
    row.setConsecutiveFailures(0);
    row.setUnrecoverableNotified(false);
    row.setNextRetryAt(now.plus(properties.getWorker().getClaimLease()));
    row.setUpdatedAt(now);
    audit(
        row, AuditEventType.POOL_DISCARD, AuditEventRecord.OUTCOME_SUCCESS, "complete", "discard");
    prewarmService.saveAndFlush(row);
    log.info(
        "[pool-worker] discard completed, persistent tombstone retained, resourceId={},"
            + " instanceName={}, attempt={}",
        row.getId(),
        row.getInstanceName(),
        row.getCurrentAttempt());
  }

  @Transactional
  public void purgeDiscardTombstones() {
    if (agentOperationProperties == null) {
      return;
    }
    Duration retention = agentOperationProperties.getOperationRetention();
    if (retention == null || retention.isZero() || retention.isNegative()) {
      return;
    }
    Instant cutoff = Instant.now().minus(retention);
    Instant now = Instant.now();
    for (PgPoolResourceEntity row : prewarmService.expiredDiscardTombstones(cutoff)) {
      if (row.getState() != PgPoolResourceState.DISCARDING
          || row.getCleanupConfirmedAt() == null
          || row.getCleanupConfirmedAt().isAfter(cutoff)
          || (row.getNextRetryAt() != null && !row.getNextRetryAt().isAfter(now))
          || prewarmService.hasActiveReference(row.getId())) {
        continue;
      }
      prewarmService.delete(row);
      log.info(
          "[pool-worker] discard tombstone purged by journal retention, resourceId={}",
          row.getId());
    }
  }

  @Transactional
  public int disableReady(String instanceName) {
    InstanceEntity instance = requireInstance(instanceName);
    List<PgPoolResourceEntity> disabled = prewarmService.disableReady(instance, Instant.now());
    for (PgPoolResourceEntity row : disabled) {
      audit(
          row,
          AuditEventType.POOL_DISABLE,
          AuditEventRecord.OUTCOME_SUCCESS,
          "disable",
          "pool_disabled");
      audit(
          row,
          AuditEventType.POOL_DISCARD,
          AuditEventRecord.OUTCOME_SUCCESS,
          "start",
          "pool_disabled_discard",
          "system",
          TriggerSource.SWEEPER);
    }
    int changed = disabled.size();
    if (changed > 0) {
      log.info(
          "[pool-worker] pool disabled, resources discarding, instanceName={}, count={}",
          instanceName,
          changed);
    }
    return changed;
  }

  @Transactional
  public int enableDisabled(String instanceName) {
    requireInstance(instanceName);
    int changed = prewarmService.enableDisabled(instanceName, Instant.now());
    if (changed > 0) {
      log.info(
          "[pool-worker] pool enabled, DISABLED resources recycling, instanceName={}, count={}",
          instanceName,
          changed);
    }
    return changed;
  }

  @Transactional
  public int shrinkReady(String instanceName, int excess) {
    InstanceEntity instance = requireInstance(instanceName);
    if (instance.getPoolCapacity() == null) {
      return 0;
    }
    int actualExcess =
        Math.toIntExact(
            Math.max(0L, prewarmService.capacityCount(instanceName) - instance.getPoolCapacity()));
    return prewarmService.shrinkReady(instanceName, Math.min(excess, actualExcess), Instant.now());
  }

  @Transactional
  public void markUnrecoverableIfNeeded(String resourceId) {
    PgPoolResourceEntity row = prewarmService.lockById(resourceId).orElse(null);
    if (row == null
        || row.getLastError() == null
        || row.getErrorSince() == null
        || row.getErrorSince().isAfter(Instant.now().minus(properties.getUnrecoverableAfter()))
        || row.isUnrecoverableNotified()) {
      return;
    }
    row.setUnrecoverableNotified(true);
    prewarmService.saveAndFlush(row);
    audit(
        row,
        AuditEventType.POOL_UNRECOVERABLE,
        AuditEventRecord.OUTCOME_FAILURE,
        "unrecoverable",
        row.getLastError());
  }

  @Transactional
  public void markUnrecoverableIfNeeded() {
    for (PgPoolResourceEntity row :
        prewarmService.unrecoverable(Instant.now().minus(properties.getUnrecoverableAfter()))) {
      markUnrecoverableIfNeeded(row.getId());
    }
  }

  @Transactional
  public void failWorkerInTransaction(String resourceId, long attempt, String safeReason) {
    PgPoolResourceEntity row = prewarmService.lockById(resourceId).orElse(null);
    if (row == null || row.getCurrentAttempt() != attempt) {
      log.info(
          "[pool-worker] stale failure ignored, resourceId={}, attempt={}, currentAttempt={}",
          resourceId,
          attempt,
          row == null ? null : row.getCurrentAttempt());
      return;
    }
    Instant now = Instant.now();
    String reason =
        safeReason == null || safeReason.isBlank() ? "pool operation failed" : safeReason;
    boolean errorChanged = !reason.equals(row.getLastError()) || row.getErrorSince() == null;
    if (errorChanged) {
      row.setErrorSince(now);
      row.setUnrecoverableNotified(false);
    }
    row.setLastError(reason);
    row.setConsecutiveFailures(row.getConsecutiveFailures() + 1);
    if (row.getState() == PgPoolResourceState.DISCARDING) {
      row.setCleanupConfirmedAt(null);
    }
    row.setAttemptStartedAt(null);
    row.setNextRetryAt(
        PoolPrewarmService.retryAt(
            row.getConsecutiveFailures(), properties.getWorker().getBackoffMax()));
    row.setUpdatedAt(now);
    prewarmService.saveAndFlush(row);
    audit(
        row,
        row.getState() == PgPoolResourceState.DISCARDING
            ? AuditEventType.POOL_DISCARD
            : AuditEventType.POOL_RECYCLE,
        AuditEventRecord.OUTCOME_FAILURE,
        "failed",
        reason);
    log.warn(
        "[pool-worker] failure recorded, resourceId={}, instanceName={}, attempt={}, state={},"
            + " reason={}",
        resourceId,
        row.getInstanceName(),
        attempt,
        row.getState(),
        reason);
  }

  private ShellRequest workerRequest(PgPoolResourceEntity row, String requestId, String agentId) {
    PoolAction action =
        switch (row.getState()) {
          case DISCARDING -> PoolAction.DISCARD;
          case REVOKING, IN_USE -> PoolAction.REVOKE;
          case PREPARING, RECYCLING -> PoolAction.RECYCLE;
          default ->
              throw new InternalErrorException(
                  SystemErrorCode.ILLEGAL_STATE, "no worker action for state " + row.getState());
        };
    SlotSpec spec = syntheticSpec(row);
    return new ShellRequest(
        row.getId(),
        row.getSchemaName(),
        row.getRoleName(),
        shellSpec(spec),
        routingInstance(row.getInstanceName()),
        spec,
        tenantId(row.getInstanceName()),
        null,
        action,
        row.getId(),
        row.getGeneration(),
        (long) row.getCurrentAttempt(),
        action == PoolAction.RECYCLE || action == PoolAction.DISCARD
            ? row.getNextSchemaName()
            : null,
        action == PoolAction.RECYCLE || action == PoolAction.DISCARD ? row.getNextRoleName() : null,
        action == PoolAction.RECYCLE || action == PoolAction.DISCARD ? row.getNextPassword() : null,
        row.getPrepareEndpoint(),
        row.getPreparePoolEndpoint(),
        requestId,
        requestId,
        agentId,
        true);
  }

  private PoolLogContext poolLogContext(
      ShellRequest request,
      PgPoolResourceState state,
      long durationMs,
      String outcome,
      String errorCode) {
    return new PoolLogContext(
        request.requestId(),
        request.slotId(),
        request.poolResourceId(),
        POSTGRESQL,
        request.instance().name(),
        request.agentId(),
        request.poolGeneration(),
        request.poolAttempt(),
        request.operationId(),
        request.poolAction() == null ? "ACQUIRE" : "DEPROVISION",
        request.poolAction() == null ? null : request.poolAction().name(),
        state == null ? null : state.name(),
        durationMs,
        outcome,
        errorCode);
  }

  private InstanceHandle routingInstance(String instanceName) {
    return new InstanceHandle(instanceName, POSTGRESQL, null, null, null, null, null);
  }

  private void validateRecycleResult(PgPoolResourceEntity row, AcquireResult result) {
    validateResult(row, result);
    if (result.connection() == null) {
      throw invalidResult(row.getId(), row.getCurrentAttempt(), "missing recycled connection");
    }
  }

  @Transactional
  public List<PgPoolResourceEntity> claimMissingInTransaction(String instanceName) {
    InstanceEntity instance =
        instances
            .lockInstance(POSTGRESQL, instanceName)
            .orElseThrow(
                () ->
                    new InternalErrorException(
                        SystemErrorCode.ILLEGAL_STATE,
                        "PG pool instance missing while claiming prewarm: " + instanceName));
    if (!prewarmService.isEligible(instance)) {
      if (log.isDebugEnabled()) {
        log.debug(
            "[pool-prewarm] instance skipped by pool switches/capability, instanceName={}",
            instanceName);
      }
      return List.of();
    }
    List<PgPoolResourceEntity> claimed = prewarmService.claimMissing(instance);
    prewarmService.markPrewarmCompletedIfReady(instance);
    for (PgPoolResourceEntity row : claimed) {
      boolean conversion = row.getSchemaName() != null;
      audit(
          row,
          conversion ? AuditEventType.POOL_RECYCLE : AuditEventType.POOL_PREWARM,
          AuditEventRecord.OUTCOME_SUCCESS,
          "start",
          conversion ? "prewarm_recycle" : "prewarm");
    }
    return claimed;
  }

  @Transactional
  public PgPoolResourceEntity claimOneInTransaction(
      String instanceName, String schemaSuffix, boolean createSchemaPrivilege) {
    InstanceEntity instance = requireInstance(instanceName);
    if (!prewarmService.isEligible(instance)) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "PG pool is disabled or unsupported for instance " + instanceName);
    }
    PgPoolResourceEntity row =
        prewarmService.claimResource(instance, schemaSuffix, createSchemaPrivilege, false);
    audit(row, AuditEventRecord.OUTCOME_SUCCESS, "start", "prewarm");
    return row;
  }

  @Transactional
  public void completeInTransaction(String resourceId, long attempt, AcquireResult result) {
    PgPoolResourceEntity preview = prewarmService.findById(resourceId).orElseThrow();
    InstanceEntity instance =
        instances
            .lockInstance(POSTGRESQL, preview.getInstanceName())
            .orElseThrow(
                () ->
                    new InternalErrorException(
                        SystemErrorCode.ILLEGAL_STATE,
                        "PG pool instance missing while completing prewarm: "
                            + preview.getInstanceName()));
    PgPoolResourceEntity row = lockResource(resourceId);
    if (row.getState() == PgPoolResourceState.DISCARDING) {
      noteDiscardTombstoneHit(row, Instant.now());
      return;
    }
    if (row.getState() != PgPoolResourceState.PREPARING
        || row.getCurrentAttempt() != attempt
        || !matches(row, attempt, result)) {
      throw staleResult(resourceId, attempt);
    }
    validateResult(row, result);
    complete(
        row, attempt, result.connection(), false, !prewarmService.isEligible(instance), instance);
    prewarmService.markPrewarmCompletedIfReady(instance);
  }

  @Transactional
  public boolean reopenDiscardTombstoneForLateAcquire(String resourceId, long attempt) {
    PgPoolResourceEntity row = prewarmService.findById(resourceId).orElse(null);
    if (row == null || row.getState() != PgPoolResourceState.DISCARDING) {
      return false;
    }
    PgPoolResourceEntity locked = lockResource(resourceId);
    if (locked.getState() != PgPoolResourceState.DISCARDING
        || attempt > locked.getCurrentAttempt()) {
      return false;
    }
    noteDiscardTombstoneHit(locked, Instant.now());
    return true;
  }

  private void noteDiscardTombstoneHit(PgPoolResourceEntity row, Instant now) {
    row.setCleanupConfirmedAt(null);
    row.setNextRetryAt(now);
    row.setAttemptStartedAt(null);
    row.setUpdatedAt(now);
    prewarmService.saveAndFlush(row);
    log.info(
        "[pool-worker] late ACQUIRE hit DISCARD tombstone, cleanup recheck scheduled,"
            + " resourceId={}, generation={}, attempt={}",
        row.getId(),
        row.getGeneration(),
        row.getCurrentAttempt());
  }

  private void complete(
      PgPoolResourceEntity row,
      long attempt,
      ResourceConnection connection,
      boolean coldStart,
      boolean recycleClosed,
      InstanceEntity instance) {
    row.setSchemaName(row.getNextSchemaName());
    row.setRoleName(row.getNextRoleName());
    row.setPassword(row.getNextPassword());
    row.setNextSchemaName(null);
    row.setNextRoleName(null);
    row.setNextPassword(null);
    row.setGeneration(row.getGeneration() + 1);
    row.setConnectionJson(connection);
    if (!coldStart) {
      row.setPrepareEndpoint(recycleClosed ? instance.getEndpoint() : null);
      row.setPreparePoolEndpoint(recycleClosed ? instance.getPoolEndpoint() : null);
    }
    row.setState(
        coldStart
            ? PgPoolResourceState.IN_USE
            : recycleClosed ? PgPoolResourceState.DISCARDING : PgPoolResourceState.READY);
    row.setLastError(null);
    row.setErrorSince(null);
    row.setConsecutiveFailures(0);
    row.setUnrecoverableNotified(false);
    row.setNextRetryAt(null);
    row.setAttemptStartedAt(null);
    row.setUpdatedAt(Instant.now());
    if (recycleClosed) {
      row.setDiscardedAt(Instant.now());
      row.setCleanupConfirmedAt(null);
    }
    prewarmService.saveAndFlush(row);
    audit(
        row,
        AuditEventRecord.OUTCOME_SUCCESS,
        "complete",
        coldStart ? "cold_start" : recycleClosed ? "prewarm_recycle" : "prewarm");
    if (recycleClosed) {
      audit(
          row,
          AuditEventType.POOL_DISCARD,
          AuditEventRecord.OUTCOME_SUCCESS,
          "start",
          "pool_closed_after_prewarm",
          "system",
          TriggerSource.SWEEPER);
    }
    log.info(
        "[pool-prewarm] resource completed, resourceId={}, instanceName={}, generation={},"
            + " attempt={}, state={}, coldStart={}",
        row.getId(),
        row.getInstanceName(),
        row.getGeneration(),
        attempt,
        row.getState(),
        coldStart);
  }

  @Transactional
  public void failInTransaction(String resourceId, long attempt, String safeReason) {
    PgPoolResourceEntity row = lockResource(resourceId);
    if (row.getState() != PgPoolResourceState.PREPARING || row.getCurrentAttempt() != attempt) {
      log.info(
          "[pool-prewarm] stale failure ignored, resourceId={}, attempt={}, currentAttempt={},"
              + " state={}",
          resourceId,
          attempt,
          row.getCurrentAttempt(),
          row.getState());
      return;
    }
    String reason = safeReason == null || safeReason.isBlank() ? "ACQUIRE failed" : safeReason;
    boolean errorChanged = !reason.equals(row.getLastError()) || row.getErrorSince() == null;
    if (errorChanged) {
      row.setErrorSince(Instant.now());
      row.setUnrecoverableNotified(false);
    }
    row.setLastError(reason);
    row.setConsecutiveFailures(row.getConsecutiveFailures() + 1);
    row.setAttemptStartedAt(null);
    row.setNextRetryAt(
        PoolPrewarmService.retryAt(
            row.getConsecutiveFailures(), properties.getWorker().getBackoffMax()));
    row.setUpdatedAt(Instant.now());
    prewarmService.saveAndFlush(row);
    audit(row, AuditEventRecord.OUTCOME_FAILURE, "failed", reason);
    log.warn(
        "[pool-prewarm] resource failed, resourceId={}, instanceName={}, attempt={}, reason={}",
        resourceId,
        row.getInstanceName(),
        attempt,
        reason);
  }

  private void executePrewarmClaim(PgPoolResourceEntity claim, SlotSpec spec) {
    String requestId = NanoIdGenerator.next("req-");
    String agentId = agentId(claim.getInstanceName());
    long startedNanos = System.nanoTime();
    Timer.Sample recycleSample = null;
    try {
      SlotDriver driver = driverResolver.resolve(POSTGRESQL, claim.getInstanceName());
      boolean conversion = claim.getSchemaName() != null;
      ShellRequest request =
          shellRequest(claim, spec, conversion ? PoolAction.RECYCLE : null, requestId, agentId);
      log.info(
          conversion
              ? "[pool-prewarm] recycle start, context={}"
              : "[pool-prewarm] acquire start, context={}",
          poolLogContext(request, PgPoolResourceState.PREPARING, 0L, "start", null));
      AcquireResult result;
      if (conversion) {
        recycleSample = poolMetrics.startRecycleTimer();
        result = driver.deprovisionPool(request);
        validateRecycleResult(claim, result);
        self.getObject()
            .recycleCompletion(
                claim.getId(),
                claim.getCurrentAttempt(),
                mapper.writeValueAsString(result.connection()),
                properties.getEmpty().isEnabled());
      } else {
        result = driver.acquire(request);
        validateResult(claim, result);
        self.getObject().completeInTransaction(claim.getId(), claim.getCurrentAttempt(), result);
      }
      if (recycleSample != null) {
        poolMetrics.recordRecycle(recycleSample, claim.getInstanceName(), "success");
      }
      log.info(
          conversion
              ? "[pool-prewarm] recycle finished, context={}"
              : "[pool-prewarm] acquire finished, context={}",
          poolLogContext(
              request,
              PgPoolResourceState.PREPARING,
              TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos),
              "success",
              null));
    } catch (RuntimeException e) {
      if (recycleSample != null) {
        poolMetrics.recordRecycle(recycleSample, claim.getInstanceName(), "failure");
      }
      onPrepareFailed(claim.getId(), claim.getCurrentAttempt(), PoolPrewarmService.safeFailure(e));
      throw e;
    }
  }

  private ShellRequest shellRequest(
      PgPoolResourceEntity claim,
      SlotSpec spec,
      PoolAction poolAction,
      String requestId,
      String agentId) {
    InstanceHandle instance =
        new InstanceHandle(claim.getInstanceName(), POSTGRESQL, null, null, null, null, null);
    boolean recycle = poolAction == PoolAction.RECYCLE;
    return new ShellRequest(
        claim.getId(),
        recycle ? claim.getSchemaName() : claim.getNextSchemaName(),
        recycle ? claim.getRoleName() : claim.getNextRoleName(),
        shellSpec(spec),
        instance,
        spec,
        tenantId(claim.getInstanceName()),
        null,
        poolAction,
        claim.getId(),
        claim.getGeneration(),
        (long) claim.getCurrentAttempt(),
        claim.getNextSchemaName(),
        claim.getNextRoleName(),
        claim.getNextPassword(),
        poolAction == null ? null : claim.getPrepareEndpoint(),
        poolAction == null ? null : claim.getPreparePoolEndpoint(),
        requestId,
        requestId,
        agentId,
        poolAction != null);
  }

  private SeedRequest seedRequest(
      PgPoolResourceEntity claim, AcquireResult result, String requestId, String agentId) {
    return new SeedRequest(
        claim.getId(),
        result.resourceName(),
        result.credentials(),
        result.connection(),
        new InstanceHandle(claim.getInstanceName(), POSTGRESQL, null, null, null, null, null),
        tenantId(claim.getInstanceName()),
        claim.getId(),
        result.poolGeneration(),
        result.poolAttempt(),
        requestId,
        requestId,
        agentId);
  }

  private String agentId(String instanceName) {
    return instances
        .findInstance(POSTGRESQL, instanceName)
        .orElseThrow(
            () ->
                new InternalErrorException(
                    SystemErrorCode.ILLEGAL_STATE,
                    "PG pool instance missing while resolving agent: " + instanceName))
        .getAgentId();
  }

  private SlotSpec syntheticSpec(PgPoolResourceEntity row) {
    ObjectNode node = mapper.createObjectNode();
    node.put("category", POSTGRESQL);
    node.put("schemaSuffix", row.getSchemaSuffix());
    node.put("createSchemaPrivilege", row.isCreateSchemaPrivilege());
    node.put("precreateResource", true);
    node.put("timeoutSeconds", 3600);
    node.put("callerApp", "pool-warmup");
    node.put("callerRun", row.getId());
    node.set(
        "seed",
        mapper
            .createObjectNode()
            .put("category", POSTGRESQL)
            .set("seedSql", mapper.createArrayNode()));
    try {
      return mapper.treeToValue(node, SlotSpec.class);
    } catch (JacksonException e) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "cannot synthesize pool warmup SlotSpec for resource " + row.getId());
    }
  }

  private ShellSpec shellSpec(SlotSpec spec) {
    return slotServices.getObject().shellSpecOf(spec);
  }

  private SeedPayload seedPayload(SlotSpec spec) {
    return slotServices.getObject().seedPayloadOf(spec);
  }

  private AcquireResult readResult(String resourceId, long attempt, String resultJson) {
    if (resultJson == null || resultJson.isBlank()) {
      throw invalidResult(resourceId, attempt, "missing result");
    }
    final AcquireResult result;
    try {
      result = mapper.readValue(resultJson, AcquireResult.class);
    } catch (JacksonException | IllegalArgumentException e) {
      throw invalidResult(resourceId, attempt, "unreadable result");
    }
    if (result == null) {
      throw invalidResult(resourceId, attempt, "null result");
    }
    return result;
  }

  private void validateResult(PgPoolResourceEntity claim, AcquireResult result) {
    if (result == null) {
      throw invalidResult(claim.getId(), claim.getCurrentAttempt(), "null result");
    }
    if (!matches(claim, claim.getCurrentAttempt(), result)) {
      throw staleResult(claim.getId(), claim.getCurrentAttempt());
    }
    if (result.connection() == null) {
      throw invalidResult(claim.getId(), claim.getCurrentAttempt(), "missing connection");
    }
    if (result.credentials() == null
        || !Objects.equals(result.credentials().username(), claim.getNextRoleName())
        || !Objects.equals(result.credentials().password(), claim.getNextPassword())) {
      throw invalidResult(claim.getId(), claim.getCurrentAttempt(), "credential identity mismatch");
    }
  }

  private static boolean matches(PgPoolResourceEntity row, long attempt, AcquireResult result) {
    return result != null
        && Objects.equals(result.poolResourceId(), row.getId())
        && result.poolGeneration() != null
        && result.poolGeneration() == row.getGeneration()
        && result.poolAttempt() != null
        && result.poolAttempt() == attempt
        && Objects.equals(result.resourceName(), row.getNextSchemaName());
  }

  private PgPoolResourceEntity lockResource(String resourceId) {
    return prewarmService
        .lockById(resourceId)
        .orElseThrow(
            () ->
                new InternalErrorException(
                    SystemErrorCode.ILLEGAL_STATE,
                    "pool resource missing while completing prepare: " + resourceId));
  }

  private InstanceEntity requireInstance(String instanceName) {
    return instances
        .lockInstance(POSTGRESQL, instanceName)
        .orElseThrow(
            () ->
                new InternalErrorException(
                    SystemErrorCode.ILLEGAL_STATE, "PG pool instance missing: " + instanceName));
  }

  private String tenantId(String instanceName) {
    return prewarmService.tenantId(instanceName);
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private void audit(PgPoolResourceEntity row, String outcome, String action, String reason) {
    audit(row, AuditEventType.POOL_PREWARM, outcome, action, reason);
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private void audit(
      PgPoolResourceEntity row,
      AuditEventType eventType,
      String outcome,
      String action,
      String reason) {
    audit(row, eventType, outcome, action, reason, "system", TriggerSource.SWEEPER);
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private void audit(
      PgPoolResourceEntity row,
      AuditEventType eventType,
      String outcome,
      String action,
      String reason,
      String operator,
      TriggerSource triggerSource) {
    Map<String, Object> detail = new LinkedHashMap<>();
    detail.put("resourceId", row.getId());
    detail.put("instanceName", row.getInstanceName());
    detail.put("generation", row.getGeneration());
    detail.put("attempt", row.getCurrentAttempt());
    detail.put("action", action);
    detail.put("reason", reason);
    auditService.record(
        AuditEventRecord.builder()
            .eventType(eventType)
            .outcome(outcome)
            .operator(operator)
            .triggerSource(triggerSource)
            .category(POSTGRESQL)
            .resourceName(row.getId())
            .failureReason(AuditEventRecord.OUTCOME_FAILURE.equals(outcome) ? reason : null)
            .detailJson(KailashMetaJson.mapper().writeValueAsString(detail))
            .build());
  }

  private static InvalidPoolAcquireResultException invalidResult(
      String resourceId, long attempt, String detail) {
    return new InvalidPoolAcquireResultException(
        "invalid pool ACQUIRE result, resourceId="
            + resourceId
            + ", attempt="
            + attempt
            + ": "
            + detail);
  }

  private static InvalidPoolAcquireResultException staleResult(String resourceId, long attempt) {
    return new InvalidPoolAcquireResultException(
        "stale pool ACQUIRE result, resourceId=" + resourceId + ", attempt=" + attempt);
  }

  public static final class InvalidPoolAcquireResultException extends InternalErrorException {
    private static final long serialVersionUID = 1L;

    public InvalidPoolAcquireResultException(String message) {
      super(SystemErrorCode.ILLEGAL_STATE, message);
    }
  }
}
