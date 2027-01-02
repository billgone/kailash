/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.facade;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.BaseException;
import com.wxcount.common.exception.BusinessException;
import com.wxcount.common.exception.ConflictException;
import com.wxcount.common.exception.ForbiddenException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.ServiceUnavailableException;
import com.wxcount.common.exception.SystemException;
import com.wxcount.kailash.cdprelay.remote.dto.RelayAuthorization;
import com.wxcount.kailash.cdprelay.seam.RelayAuthorizer.SlotView;
import com.wxcount.kailash.engine.auth.service.Authz;
import com.wxcount.kailash.engine.observability.KailashMetrics;
import com.wxcount.kailash.engine.placement.service.PlacementIdentity;
import com.wxcount.kailash.engine.placement.service.ProviderSnapshotGuard;
import com.wxcount.kailash.engine.pool.service.PoolPrewarmService;
import com.wxcount.kailash.engine.slot.SlotTimeoutProperties;
import com.wxcount.kailash.engine.slot.SlotWaitProperties;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import com.wxcount.kailash.engine.slot.repository.PgPoolResourceEntity;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.engine.slot.repository.SnapshotEntity;
import com.wxcount.kailash.engine.slot.service.AcquireRecoveryException;
import com.wxcount.kailash.engine.slot.service.SlotProvisioningException;
import com.wxcount.kailash.engine.slot.service.SlotService;
import com.wxcount.kailash.sdk.api.SlotApi;
import com.wxcount.kailash.sdk.audit.TriggerSource;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.AcquireRequest;
import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import com.wxcount.kailash.sdk.dto.ProvisionRequest;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.dto.Snapshot;
import com.wxcount.kailash.sdk.dto.SnapshotCreateRequest;
import com.wxcount.kailash.sdk.dto.WhenFull;
import com.wxcount.kailash.sdk.error.AuthErrorCode;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.slot.CredentialGroupInProgressException;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Slf4j

@SuppressWarnings({"PMD.CouplingBetweenObjects", "PMD.ExcessivePublicCount"})
public class SlotFacade implements SlotApi {

  private final SlotService slotService;
  private final InstanceService instanceService;
  @Autowired private PoolFacade poolFacade;
  private final SlotWaitProperties waitProperties;
  private final Sleeper sleeper;
  private final ObjectFactory<SlotFacade> self;
  private final KailashMetrics metrics;
  private final SlotTimeoutProperties slotTimeoutProperties;
  private final ProviderSnapshotGuard providerSnapshotGuard;

  private final ThreadLocal<Boolean> enteredPoolAttempt = new ThreadLocal<>();

  private final ConcurrentMap<String, ReadWriteLock> instanceLocks = new ConcurrentHashMap<>();

  public SlotFacade(
      SlotService slotService,
      InstanceService instanceService,
      SlotWaitProperties waitProperties,
      Sleeper sleeper,
      ObjectFactory<SlotFacade> self,
      KailashMetrics metrics,
      SlotTimeoutProperties slotTimeoutProperties,
      ProviderSnapshotGuard providerSnapshotGuard) {
    this.slotService = slotService;
    this.instanceService = instanceService;
    this.waitProperties = waitProperties;
    this.sleeper = sleeper;
    this.self = self;
    this.metrics = metrics;
    this.slotTimeoutProperties = slotTimeoutProperties;
    this.providerSnapshotGuard = providerSnapshotGuard;
  }

  private <T> T timeSlotPhase(String operation, String phase, Supplier<T> action) {
    long startNanos = System.nanoTime();
    String outcome = "failure";
    try {
      T result = action.get();
      outcome = "success";
      return result;
    } finally {
      metrics.recordSlotPhase(
          operation, phase, outcome, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos));
    }
  }

  private void timeSlotPhase(String operation, String phase, Runnable action) {
    timeSlotPhase(
        operation,
        phase,
        () -> {
          action.run();
          return null;
        });
  }

  public <T> T withInstanceReadLock(String category, String instanceName, Supplier<T> action) {
    if (instanceName == null) {
      return action.get();
    }
    ReadWriteLock lock =
        instanceLocks.computeIfAbsent(
            category + ":" + instanceName, key -> new ReentrantReadWriteLock());
    lock.readLock().lock();
    try {
      return action.get();
    } finally {
      lock.readLock().unlock();
    }
  }

  public void withInstanceReadLock(String category, String instanceName, Runnable action) {
    withInstanceReadLock(
        category,
        instanceName,
        () -> {
          action.run();
          return null;
        });
  }

  public <T> T withInstanceWriteLock(String category, String instanceName, Supplier<T> action) {
    if (instanceName == null) {
      return action.get();
    }
    ReadWriteLock lock =
        instanceLocks.computeIfAbsent(
            category + ":" + instanceName, key -> new ReentrantReadWriteLock());
    lock.writeLock().lock();
    try {
      return action.get();
    } finally {
      lock.writeLock().unlock();
    }
  }

  public void withInstanceWriteLock(String category, String instanceName, Runnable action) {
    withInstanceWriteLock(
        category,
        instanceName,
        () -> {
          action.run();
          return null;
        });
  }

  @Override
  public Slot acquire(AcquireRequest request) {
    return acquireWithWait(request, AuthContext.get().userId());
  }

  private Slot acquireOnce(AcquireRequest request, String owner, PlacementIdentity identity) {
    return acquireOnce(request, owner, identity, false);
  }

  private Slot acquireOnce(
      AcquireRequest request, String owner, PlacementIdentity identity, boolean idempotencyRetry) {
    enteredPoolAttempt.remove();
    long startMillis = System.currentTimeMillis();

    Slot idempotent = idempotentPrecheckOrNull(request, owner);
    if (idempotent != null) {
      return idempotent;
    }
    ResolvedSnapshot snapshot =
        resolveSnapshotRef(request, identity.tenantId());
    SlotEntity slot;
    try {
      slot =
          timeSlotPhase(
              "acquire",
              "placement",
              () ->
                  self.getObject()
                      .acquireClaimInTransaction(
                          request, owner, snapshot.affinity(), identity, startMillis));
    } catch (InternalErrorException e) {
      if (e.getArgs() != null
          && e.getArgs().length == 1
          && e.getArgs()[0] instanceof PoolFacade.ColdStartRequired required) {
        return acquireColdStart(request, owner, identity, required, startMillis, idempotencyRetry);
      }
      throw e;
    } catch (UnsupportedOperationException e) {

      if (snapshot.snapshotRef() == null) {
        throw e;
      }
      throw templateDistributionUnsupported(request.spec().category(), e);
    } catch (DataIntegrityViolationException e) {

      if (!SlotService.isIdempotencyKeyViolation(e)) {
        throw e;
      }
      return onIdempotencyCollision(request, owner, identity, idempotencyRetry);
    }
    if (slot.getPoolResourceId() != null
        && (slot.getStatus() == SlotStatus.ALLOCATED
            || slot.getStatus() == SlotStatus.PROVISIONED)) {
      return slotService.toSlot(slot);
    }
    try {
      AcquireResult out;
      try {

        out =
            timeSlotPhase(
                "acquire",
                "driver",
                () ->
                    withInstanceReadLock(
                        slot.getCategory(),
                        slot.getInstanceName(),
                        () -> slotService.driverAcquire(slot, snapshot.snapshotRef())));
      } catch (UnsupportedOperationException e) {

        if (snapshot.snapshotRef() == null) {
          throw e;
        }
        throw templateDistributionUnsupported(request.spec().category(), e);
      }

      timeSlotPhase(
          "acquire",
          "write-back",
          () -> self.getObject().acquireWriteBackInTransaction(slot.getSlotId(), out));

      if (snapshot.snapshotRef() == null) {
        timeSlotPhase(
            "acquire",
            "provision",
            () ->
                withInstanceReadLock(
                    slot.getCategory(),
                    slot.getInstanceName(),
                    () -> slotService.driverProvisionAfterAcquire(slot, out)));
      }
      SeedSpec seed = request.spec().seed();
      boolean seeded = snapshot.snapshotRef() != null || (seed != null && !seed.isEmpty());
      return timeSlotPhase(
          "acquire",
          "finalize",
          () ->
              self.getObject()
                  .acquireFinalizeInTransaction(
                      slot.getSlotId(), out, seeded, request.snapshotId(), startMillis, identity));
    } catch (CredentialGroupInProgressException e) {

      log.info(
          "[slot-facade] credential group still in progress, no resources to deprovision,"
              + " deleting ALLOCATING row: slotId={}, category={}",
          slot.getSlotId(),
          request.spec().category());
      self.getObject().acquireAbortInTransaction(slot, e, startMillis, true);
      throw e;
    } catch (RuntimeException e) {

      log.warn(
          "[slot-facade] acquire failed, slotId={}, category={}, aborting (deprovision, then"
              + " delete or retain ALLOCATING row)",
          slot.getSlotId(),
          request.spec().category(),
          e);

      AcquireResult recovery = acquireRecoveryOf(e);
      if (recovery != null) {
        try {
          self.getObject().acquireWriteBackInTransaction(slot.getSlotId(), recovery);
        } catch (RuntimeException recoveryFailure) {
          log.warn(
              "[slot-facade] failed to persist agent acquire recovery, slotId={}, resource={}",
              slot.getSlotId(),
              recovery.resourceName(),
              recoveryFailure);
          e.addSuppressed(recoveryFailure);
        }
        slot.setResourceName(recovery.resourceName());
        slot.setCredentials(recovery.credentials());
      }
      boolean deprovisionSucceeded = false;
      try {
        deprovisionWithGuard(slot, TriggerSource.API, true, startMillis);
        deprovisionSucceeded = true;
      } catch (RuntimeException cleanupEx) {
        log.warn(
            "[slot-facade] acquire abort deprovision failed (half-built resources may remain;"
                + " retaining ALLOCATING row for sweeper retry): slotId={}",
            slot.getSlotId(),
            cleanupEx);
      }
      self.getObject().acquireAbortInTransaction(slot, e, startMillis, deprovisionSucceeded);
      throw e;
    }
  }

  private Slot idempotentPrecheckOrNull(AcquireRequest request, String owner) {
    String key = request.idempotencyKey();
    if (key == null || request.spec() == null) {
      return null;
    }
    slotService.validateIdempotencyKey(key);
    return slotService
        .findIdempotentSlot(owner, request.spec().category(), key)
        .map(
            hit -> {
              Slot out =
                  slotService.dispatchIdempotentHit(key, hit, request.spec(), request.snapshotId());

              metrics.incrementIdempotentHit();
              return out;
            })
        .orElse(null);
  }

  private Slot onIdempotencyCollision(
      AcquireRequest request, String owner, PlacementIdentity identity, boolean retrying) {
    metrics.incrementIdempotencyCollision();
    log.info(
        "[slot-facade] idempotent acquire collision: key={}, category={}",
        request.idempotencyKey(),
        request.spec().category());
    Slot hit = idempotentPrecheckOrNull(request, owner);
    if (hit != null) {
      return hit;
    }
    if (retrying) {
      throw new ConflictException(
          SlotErrorCode.SLOT_TRANSITIONAL,
          "idempotencyKey '"
              + request.idempotencyKey()
              + "' is under concurrent acquisition, retry later");
    }
    return acquireOnce(request, owner, identity, true);
  }

  static SystemException templateDistributionUnsupported(
      String category, UnsupportedOperationException cause) {
    return new SystemException(
        SlotErrorCode.TEMPLATE_DISTRIBUTION_UNSUPPORTED,
        "category "
            + category
            + " does not support snapshot template distribution: "
            + cause.getMessage(),
        cause);
  }

  private ResolvedSnapshot resolveSnapshotRef(AcquireRequest request, String requesterTenantId) {
    String snapshotId = request.snapshotId();
    if (snapshotId == null) {
      return new ResolvedSnapshot(null, null);
    }
    SnapshotEntity snap = slotService.findSnapshotOrThrow(snapshotId);
    Authz.checkSnapshotOwner(snap, AuthContext.get());
    if (snap.getSnapshotRef() == null) {
      throw new ConflictException(
          SlotErrorCode.SLOT_TRANSITIONAL,
          "snapshot " + snapshotId + " is still being created (PENDING), retry later");
    }
    if (!snap.getCategory().equals(request.spec().category())) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "snapshot category ["
              + snap.getCategory()
              + "] does not match spec category ["
              + request.spec().category()
              + "]");
    }

    providerSnapshotGuard.requireUsableByTenant(snap.getAgentId(), requesterTenantId);

    return new ResolvedSnapshot(
        snap.getSnapshotRef(),
        new InstanceService.SnapshotAffinity(snap.getSourceInstanceName(), snap.getAgentId()));
  }

  private record ResolvedSnapshot(String snapshotRef, InstanceService.SnapshotAffinity affinity) {}

  @Transactional
  public SlotEntity acquireClaimInTransaction(
      AcquireRequest request,
      String owner,
      InstanceService.SnapshotAffinity snapshotAffinity,
      PlacementIdentity identity,
      long startMillis) {
    SlotSpec spec = slotService.validateAcquireRequest(request, snapshotAffinity);
    if (SlotService.isPooledPgRequest(spec, snapshotAffinity)) {
      SlotEntity pooled =
          acquirePooledClaimInTransaction(request, owner, identity, spec, startMillis);
      if (pooled != null) {
        return pooled;
      }
      return slotService.assembleSlowAllocating(
          request, owner, snapshotAffinity, identity, spec, spec.category());
    }
    return slotService.assembleSlowAllocating(
        request, owner, snapshotAffinity, identity, spec, spec.category());
  }

  private SlotEntity acquirePooledClaimInTransaction(
      AcquireRequest request,
      String owner,
      PlacementIdentity identity,
      SlotSpec spec,
      long startMillis) {
    boolean explicit = Boolean.TRUE.equals(spec.pool().empty());
    if (!poolFacade.isServerPoolEnabled()) {
      if (explicit) {
        throw new BadRequestException(
            SlotErrorCode.SPEC_FIELD_INVALID,
            "pool.empty=true 无法交付：服务端未启用 PostgreSQL 空资源池（kailash.pool.empty.enabled=false）；请启用相应开关或显式设置 pool.empty=false 走慢路");
      }
      return null;
    }
    List<InstanceEntity> capable =
        instanceService.findInstances(spec.category()).stream()
            .filter(
                row ->
                    row.getCapabilities() != null && row.getCapabilities().contains("EMPTY_POOL"))
            .toList();
    if (capable.isEmpty()) {
      if (explicit) {
        throw new BadRequestException(
            SlotErrorCode.SPEC_FIELD_INVALID,
            "pool.empty=true 无法交付：没有 driver 声明 EMPTY_POOL 能力的 PostgreSQL 实例；请启用相应开关或显式设置 pool.empty=false 走慢路");
      }
      return null;
    }
    List<InstanceEntity> enabled =
        capable.stream().filter(poolFacade::isReadyForAllocation).toList();
    if (enabled.isEmpty()) {
      if (explicit) {
        boolean configured = capable.stream().anyMatch(poolFacade::isPoolEligible);
        throw new BadRequestException(
            SlotErrorCode.SPEC_FIELD_INVALID,
            "pool.empty=true 无法交付："
                + (configured ? "实例初始预热尚未完成" : "所有可用 agent 均关闭了 pool_empty_enabled，或实例缺少空池声明"));
      }
      return null;
    }
    enteredPoolAttempt.set(Boolean.TRUE);
    InstanceService.PoolPlacement placement;
    try {
      placement =
          instanceService.rankPoolCandidates(spec.category(), spec.version(), identity, enabled);
    } catch (ServiceUnavailableException e) {
      if (e.getErrorCode() == SlotErrorCode.NO_CAPACITY) {
        poolFacade.recordAcquire("no_capacity");
      }
      throw e;
    }
    ShellSpec shell = slotService.shellSpecOf(spec);
    for (int round = 0; round < 2; round++) {
      SlotEntity claimed =
          claimReadyFromCandidates(request, owner, identity, placement, shell, startMillis);
      if (claimed != null) {
        return claimed;
      }
    }
    poolFacade.recordAcquire("miss");
    PoolFacade.ColdStartRequired required =
        new PoolFacade.ColdStartRequired(
            placement.rankedTargets(), shell, placement.providerFallback());
    throw new InternalErrorException(
        SystemErrorCode.ILLEGAL_STATE, "pool cold start required", new Object[] {required});
  }

  private SlotEntity claimReadyFromCandidates(
      AcquireRequest request,
      String owner,
      PlacementIdentity identity,
      InstanceService.PoolPlacement placement,
      ShellSpec shell,
      long startMillis) {
    for (InstanceEntity candidate : placement.rankedTargets()) {
      slotService.validatePooledAgentWire(request, candidate.getName());
      for (PgPoolResourceEntity ready :
          poolFacade.findReady(
              candidate.getName(),
              shell.suffix(),
              Boolean.TRUE.equals(shell.createSchemaPrivilege()))) {
        SlotEntity claimed =
            poolFacade.claimReadyAndCreateSlot(
                request, owner, identity, ready, placement.providerFallback(), startMillis);
        if (claimed != null) {
          poolFacade.recordAcquire("hit");
          return claimed;
        }
      }
    }
    return null;
  }

  private Slot acquireColdStart(
      AcquireRequest request,
      String owner,
      PlacementIdentity identity,
      PoolFacade.ColdStartRequired required,
      long startMillis,
      boolean idempotencyRetry) {
    RuntimeException lastFailure = null;
    for (InstanceEntity candidate : required.candidates()) {
      PoolFacade.ColdStartClaim claim = null;
      try {
        claim =
            self.getObject()
                .claimGroupConversionAttemptInTransaction(
                    request,
                    owner,
                    identity,
                    candidate,
                    required.shell(),
                    required.providerFallback());
      } catch (DataIntegrityViolationException e) {
        if (SlotService.isIdempotencyKeyViolation(e)) {
          return onIdempotencyCollision(request, owner, identity, idempotencyRetry);
        }
        lastFailure = e;
      } catch (RuntimeException e) {
        lastFailure = e;
        log.warn(
            "[pool-cold-start] group conversion claim failed, instanceName={}, reason={}",
            candidate.getName(),
            PoolPrewarmService.safeFailure(e));
      }
      if (claim == null) {
        log.info(
            "[pool-cold-start] claiming candidate, instanceName={}, category={}",
            candidate.getName(),
            candidate.getCategory());
        try {
          claim =
              self.getObject()
                  .claimColdStartAttemptInTransaction(
                      request,
                      owner,
                      identity,
                      candidate,
                      required.shell(),
                      required.providerFallback());
        } catch (DataIntegrityViolationException e) {
          if (SlotService.isIdempotencyKeyViolation(e)) {
            return onIdempotencyCollision(request, owner, identity, idempotencyRetry);
          }
          lastFailure = e;
          continue;
        } catch (RuntimeException e) {
          lastFailure = e;
          log.warn(
              "[pool-cold-start] candidate claim failed, instanceName={}, reason={}",
              candidate.getName(),
              PoolPrewarmService.safeFailure(e));
          continue;
        }
      }
      if (claim == null) {
        continue;
      }
      AcquireResult result;
      try {
        result = poolFacade.executeColdStartClaim(claim, request.spec());
      } catch (RuntimeException e) {
        poolFacade.failColdStartClaim(claim, e);
        lastFailure = e;
        if (request.idempotencyKey() != null) {
          throw e;
        }
        continue;
      }
      try {
        SlotEntity completed =
            self.getObject()
                .completeColdStartAttemptInTransaction(
                    claim, result, hasSeed(request), startMillis, identity);
        if (completed == null) {
          lastFailure =
              new InternalErrorException(
                  SystemErrorCode.ILLEGAL_STATE,
                  "pool preparation result is stale because pool resource was discarded: "
                      + claim.resource().getId());
          if (request.idempotencyKey() != null) {
            throw lastFailure;
          }
          continue;
        }
        return slotService.toSlot(completed);
      } catch (DataIntegrityViolationException e) {
        if (SlotService.isIdempotencyKeyViolation(e)) {
          return onIdempotencyCollision(request, owner, identity, idempotencyRetry);
        }
        lastFailure = e;
        if (request.idempotencyKey() != null) {
          throw e;
        }
      } catch (RuntimeException e) {
        lastFailure = e;
        if (request.idempotencyKey() != null) {
          throw e;
        }
      }
    }
    if (lastFailure != null) {
      throw lastFailure;
    }
    throw new ServiceUnavailableException(
        SlotErrorCode.NO_CAPACITY,
        "all PostgreSQL pool candidates are full or unavailable for pool preparation");
  }

  @Transactional
  public PoolFacade.ColdStartClaim claimGroupConversionAttemptInTransaction(
      AcquireRequest request,
      String owner,
      PlacementIdentity identity,
      InstanceEntity candidate,
      ShellSpec shell,
      boolean providerFallback) {
    slotService.checkTotalCapacity(request.spec().category());
    slotService.validatePooledAgentWire(request, candidate.getName());
    return poolFacade.claimGroupConversionAndCreatePlaceholder(
        request, owner, identity, candidate, shell, providerFallback);
  }

  @Transactional
  public PoolFacade.ColdStartClaim claimColdStartAttemptInTransaction(
      AcquireRequest request,
      String owner,
      PlacementIdentity identity,
      InstanceEntity candidate,
      ShellSpec shell,
      boolean providerFallback) {
    slotService.checkTotalCapacity(request.spec().category());
    slotService.validatePooledAgentWire(request, candidate.getName());
    return poolFacade.claimColdStartAndCreatePlaceholder(
        request, owner, identity, candidate, shell, providerFallback);
  }

  @Transactional
  public SlotEntity completeColdStartAttemptInTransaction(
      PoolFacade.ColdStartClaim claim,
      AcquireResult result,
      boolean seeded,
      long startMillis,
      PlacementIdentity identity) {
    return poolFacade.completeColdStartClaim(claim, result, seeded, startMillis, identity);
  }

  private static boolean hasSeed(AcquireRequest request) {
    return request.spec().seed() != null && !request.spec().seed().isEmpty();
  }

  @Transactional
  public void acquireWriteBackInTransaction(String slotId, AcquireResult out) {
    slotService.persistAcquireWriteBack(slotId, out);
  }

  @Transactional
  public Slot acquireFinalizeInTransaction(
      String slotId,
      AcquireResult out,
      boolean seeded,
      String snapshotId,
      long startMillis,
      PlacementIdentity identity) {

    return slotService.toSlot(
        slotService.finalizeAcquire(slotId, out, seeded, snapshotId, startMillis, identity));
  }

  @Transactional
  public void acquireAbortInTransaction(
      SlotEntity slot, RuntimeException cause, long startMillis, boolean deprovisionSucceeded) {
    slotService.abortAcquire(slot, cause, startMillis, deprovisionSucceeded);
  }

  public Slot acquireWithWait(AcquireRequest request, String owner) {
    long metricsStart = System.currentTimeMillis();
    try {

      PlacementIdentity identity =
          new PlacementIdentity(Authz.tenantOf(AuthContext.get()), request.clientId());
      if (request.whenFull() != WhenFull.WAIT) {
        return acquireOnce(request, owner, identity);
      }
      Instant deadline = Instant.now().plus(waitProperties.getWaitTimeout());
      BaseException last = null;
      while (Instant.now().isBefore(deadline)) {
        try {
          return acquireOnce(request, owner, identity);
        } catch (ServiceUnavailableException | ConflictException e) {
          if (!isWaitRetryable(e)) {
            throw e;
          }
          last = e;
          if (Boolean.TRUE.equals(enteredPoolAttempt.get())) {
            poolFacade.recordAcquire("wait");
          }

          log.info(
              "[slot-facade] WAIT retry, category={}, errorCode={}",
              request.spec().category(),
              e.getErrorCode());
          try {
            sleeper.sleep(waitProperties.getWaitPollInterval());
          } catch (InterruptedException ie) {

            Thread.currentThread().interrupt();
            log.warn(
                "[slot-facade] WAIT interrupted, category={}, errorCode={}",
                request.spec().category(),
                e.getErrorCode(),
                ie);
            throw e;
          }
        }
      }

      log.warn(
          "[slot-facade] WAIT timeout after {}, category={}, lastErrorCode={}",
          waitProperties.getWaitTimeout(),
          request.spec().category(),
          last == null ? null : last.getErrorCode());
      throw new ServiceUnavailableException(
          SlotErrorCode.NO_CAPACITY, "wait timeout after " + waitProperties.getWaitTimeout(), last);
    } finally {

      metrics.recordAcquire(System.currentTimeMillis() - metricsStart);
      enteredPoolAttempt.remove();
    }
  }

  private static boolean isWaitRetryable(BaseException failure) {
    return failure.getErrorCode() == SlotErrorCode.NO_CAPACITY
        || (failure instanceof ConflictException
            && failure.getErrorCode() == SlotErrorCode.SLOT_TRANSITIONAL);
  }

  @Override
  public void provision(String slotId, ProvisionRequest body) {
    long startMillis = System.currentTimeMillis();
    SlotEntity slot = self.getObject().provisionClaimInTransaction(slotId, body, AuthContext.get());
    SeedSpec seed = body == null ? null : body.spec();
    try {
      withInstanceReadLock(
          slot.getCategory(),
          slot.getInstanceName(),
          () -> slotService.driverProvision(slot, seed));
    } catch (RuntimeException e) {

      log.warn(
          "[slot-facade] provision failed, slotId={}, category={}, deprovisioning then marking"
              + " FAILED",
          slotId,
          slot.getCategory(),
          e);

      try {
        deprovisionWithGuard(slot, TriggerSource.API, false, startMillis);
      } catch (RuntimeException cleanupEx) {
        log.warn(
            "[slot-facade] provision failure deprovision failed (half-built resources may remain,"
                + " release retry will converge): slotId={}",
            slotId,
            cleanupEx);
      }
      self.getObject().provisionFailInTransaction(slot, seed, e, startMillis);
      throw provisioningFailure(e);
    }
    self.getObject().provisionFinalizeInTransaction(slotId, seed, startMillis);
  }

  @Transactional
  public SlotEntity provisionClaimInTransaction(
      String slotId, ProvisionRequest body, AuthContext.CurrentUser requester) {
    SlotEntity slot = slotService.lockSlotOrThrow(slotId);
    Authz.checkSlotOwner(slot, requester);
    slotService.claimProvisioning(slot, body);
    return slot;
  }

  @Transactional
  public void provisionFinalizeInTransaction(String slotId, SeedSpec seed, long startMillis) {
    slotService.finalizeProvision(slotId, seed, startMillis);
  }

  @Transactional
  public void provisionFailInTransaction(
      SlotEntity slot, SeedSpec seed, RuntimeException cause, long startMillis) {
    slotService.failProvision(slot, seed, cause, startMillis);
  }

  @Override
  public void release(String slotId) {

    releaseOrchestrated(slotId, TriggerSource.API);
  }

  public void releaseInternal(String slotId, TriggerSource triggerSource) {
    releaseOrchestrated(slotId, triggerSource);
  }

  private void releaseOrchestrated(String slotId, TriggerSource triggerSource) {
    long startMillis = System.currentTimeMillis();
    SlotEntity slot = claimReleaseWithRetry(slotId);
    if (slot.getPoolResourceId() != null) {
      PoolFacade.RevokedLease lease = poolFacade.beginRevoke(slotId, triggerSource, startMillis);
      timeSlotPhase("release", "driver", () -> poolFacade.revokeLease(lease));
      return;
    }
    try {
      timeSlotPhase(
          "release",
          "driver",
          () ->
              deprovisionWithGuard(
                  slot, () -> slotService.closeRelayBridge(slotId, triggerSource)));
    } catch (RuntimeException e) {

      self.getObject().releaseRevertInTransaction(slotId, e, triggerSource, startMillis);
      throw e;
    }
    timeSlotPhase(
        "release",
        "finalize",
        () -> self.getObject().releaseFinalizeInTransaction(slotId, triggerSource, startMillis));
  }

  private SlotEntity claimReleaseWithRetry(String slotId) {
    ConflictException last = null;
    for (int attempt = 1; attempt <= slotTimeoutProperties.getClaimRetryAttempts(); attempt++) {
      try {
        return timeSlotPhase(
            "release", "placement", () -> self.getObject().releaseClaimInTransaction(slotId));
      } catch (ConflictException e) {
        if (e.getErrorCode() != SlotErrorCode.SLOT_TRANSITIONAL) {
          throw e;
        }
        last = e;
        if (attempt < slotTimeoutProperties.getClaimRetryAttempts()) {
          log.info(
              "[slot-facade] release claim hit transitional slot, retrying: slotId={},"
                  + " attempt={}/{}",
              slotId,
              attempt,
              slotTimeoutProperties.getClaimRetryAttempts());
          try {
            sleeper.sleep(slotTimeoutProperties.getClaimRetryBackoff());
          } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            throw last;
          }
        }
      }
    }
    throw last;
  }

  @Transactional
  public SlotEntity releaseClaimInTransaction(String slotId) {
    SlotEntity slot = slotService.lockSlotOrThrow(slotId);
    Authz.checkSlotOwner(slot, AuthContext.get());
    slotService.claimRelease(slot);
    return slot;
  }

  private static AcquireResult acquireRecoveryOf(Throwable failure) {
    for (Throwable suppressed : failure.getSuppressed()) {
      if (suppressed instanceof AcquireRecoveryException recovery) {
        return recovery.acquireResult();
      }
    }
    return null;
  }

  void deprovisionWithGuard(SlotEntity slot) {
    deprovisionWithGuard(slot, TriggerSource.API);
  }

  void deprovisionWithGuard(SlotEntity slot, TriggerSource triggerSource) {
    deprovisionWithGuard(slot, triggerSource, true, 0L);
  }

  void deprovisionWithGuard(
      SlotEntity slot, TriggerSource triggerSource, boolean deleteSlotOnSuccess, long startMillis) {
    deprovisionWithGuard(slot, () -> {}, deleteSlotOnSuccess, triggerSource, startMillis);
  }

  private void deprovisionWithGuard(SlotEntity slot, Runnable beforeDeprovision) {
    deprovisionWithGuard(slot, beforeDeprovision, true, TriggerSource.API, 0L);
  }

  private void deprovisionWithGuard(
      SlotEntity slot,
      Runnable beforeDeprovision,
      boolean deleteSlotOnSuccess,
      TriggerSource triggerSource,
      long startMillis) {
    self.getObject().deprovisionGuardInTransaction(slot);
    if (slot.getPoolResourceId() != null) {
      PoolFacade.RevokedLease lease =
          poolFacade.beginRevoke(slot.getSlotId(), triggerSource, startMillis);
      if (lease == null) {
        return;
      }
      withInstanceReadLock(
          slot.getCategory(),
          slot.getInstanceName(),
          () -> {
            beforeDeprovision.run();
            poolFacade.revokeLease(lease, deleteSlotOnSuccess);
          });
      return;
    }
    withInstanceReadLock(
        slot.getCategory(),
        slot.getInstanceName(),
        () -> {
          beforeDeprovision.run();
          slotService.driverDeprovision(slot);
        });
  }

  @Transactional
  public void deprovisionGuardInTransaction(SlotEntity slot) {
    slotService.guardDeprovision(slot);
  }

  @Transactional
  public void releaseRevertInTransaction(
      String slotId, RuntimeException cause, TriggerSource triggerSource, long startMillis) {
    slotService.revertRelease(slotId, cause, triggerSource, startMillis);
  }

  @Transactional
  public void releaseFinalizeInTransaction(
      String slotId, TriggerSource triggerSource, long startMillis) {
    slotService.finalizeRelease(slotId, triggerSource, startMillis);
  }

  @Transactional(readOnly = true)
  public List<SlotEntity> listExpiredSlots() {
    return slotService.listExpiredSlots();
  }

  @Transactional(readOnly = true)
  public List<SlotEntity> listStuckTransitional(Duration threshold) {
    return slotService.listStuckTransitional(threshold);
  }

  @Transactional(readOnly = true)
  public List<SlotEntity> listSlotsForReconcile(String category, String instanceName) {
    return slotService.listSlotsForReconcile(category, instanceName);
  }

  @Transactional
  public boolean markMissingResourceFailed(String slotId) {
    return slotService.markMissingResourceFailed(slotId);
  }

  @Transactional(readOnly = true)
  public List<InstanceDescriptor> listInstancesOf(String category) {
    return instanceService.list(category);
  }

  public SlotDriver resolveInstanceDriver(String category, String instanceName) {
    return slotService.resolveInstanceDriver(category, instanceName);
  }

  public void reconcileStuckSlot(SlotEntity stuck) {
    long startMillis = System.currentTimeMillis();
    String slotId = stuck.getSlotId();
    SlotStatus status = stuck.getStatus();
    switch (status) {
      case ALLOCATING -> {
        if (!self.getObject().reconcileClaimInTransaction(slotId, status)) {
          return;
        }

        deprovisionWithGuard(stuck, TriggerSource.SWEEPER, true, startMillis);
        if (stuck.getPoolResourceId() == null) {
          self.getObject().reconcileAllocatingInTransaction(slotId, startMillis);
        }
        log.info(
            "[slot-timeout] reconciled stuck slot: slotId={}, status={},"
                + " action=try-driver-deprovision+delete (PG derived-group acquire placeholder is"
                + " no-op)",
            slotId,
            status);
      }
      case RELEASING -> {
        if (!self.getObject().reconcileClaimInTransaction(slotId, status)) {
          return;
        }

        deprovisionWithGuard(stuck, TriggerSource.SWEEPER, true, startMillis);
        if (stuck.getPoolResourceId() == null) {
          self.getObject().releaseFinalizeInTransaction(slotId, TriggerSource.SWEEPER, startMillis);
        }
        log.info(
            "[slot-timeout] reconciled stuck slot: slotId={}, status={}, action=deprovision+delete",
            slotId,
            status);
      }
      case PROVISIONING -> {
        if (!self.getObject().reconcileClaimInTransaction(slotId, status)) {
          return;
        }
        if (stuck.getPoolResourceId() != null) {
          deprovisionWithGuard(stuck, TriggerSource.SWEEPER, false, startMillis);
          if (!self.getObject().markRevokedProvisioningFailedInTransaction(slotId)) {
            return;
          }
          log.info(
              "[slot-timeout] reconciled stuck slot: slotId={}, status={},"
                  + " action=pool-revoke+mark-failed",
              slotId,
              status);
          return;
        }
        self.getObject().reconcileProvisioningInTransaction(slotId);
        log.info(
            "[slot-timeout] reconciled stuck slot: slotId={}, status={}, action=mark-failed",
            slotId,
            status);
      }
      case SNAPSHOTTING -> {
        if (!self.getObject().reconcileClaimInTransaction(slotId, status)) {
          return;
        }
        int deletedPending = self.getObject().reconcileSnapshottingInTransaction(slotId);
        log.info(
            "[slot-timeout] reconciled stuck slot: slotId={}, status={},"
                + " action=restore-prev(delete-pending-snapshot={})",
            slotId,
            status,
            deletedPending);
      }
      case RESTORING -> {
        if (!self.getObject().reconcileClaimInTransaction(slotId, status)) {
          return;
        }
        self.getObject().reconcileRestoringInTransaction(slotId);
        log.info(
            "[slot-timeout] reconciled stuck slot: slotId={}, status={}, action=restore-prev",
            slotId,
            status);
      }

      default ->
          throw new InternalErrorException(
              SystemErrorCode.ILLEGAL_STATE,
              "reconcileStuckSlot only accepts transitional states, got: " + status);
    }
  }

  @Transactional
  public boolean reconcileClaimInTransaction(String slotId, SlotStatus status) {
    boolean claimed = slotService.claimStuckSlot(slotId, status);
    if (!claimed && log.isDebugEnabled()) {
      log.debug(
          "[slot-timeout] stuck slot already claimed or transitioned, skip: slotId={}, status={}",
          slotId,
          status);
    }
    return claimed;
  }

  @Transactional
  public void reconcileAllocatingInTransaction(String slotId, long startMillis) {
    slotService.reconcileAllocating(slotId, startMillis);
  }

  @Transactional
  public void reconcileProvisioningInTransaction(String slotId) {
    slotService.reconcileProvisioning(slotId);
  }

  @Transactional
  public boolean markRevokedProvisioningFailedInTransaction(String slotId) {
    return slotService.markRevokedProvisioningFailed(slotId);
  }

  @Transactional
  public int reconcileSnapshottingInTransaction(String slotId) {
    return slotService.reconcileSnapshotting(slotId);
  }

  @Transactional
  public void reconcileRestoringInTransaction(String slotId) {
    slotService.reconcileRestoring(slotId);
  }

  @Override
  public Snapshot snapshot(String slotId, SnapshotCreateRequest body) {
    long startMillis = System.currentTimeMillis();

    boolean autoDeleteOnRelease = body == null || body.effectiveAutoDeleteOnRelease();
    SlotSnapshotClaim claim =
        self.getObject().snapshotClaimInTransaction(slotId, autoDeleteOnRelease);
    SlotEntity slot = claim.slot();
    String snapId = claim.snapshot().getSnapshotId();
    SlotService.SnapshotOutcome outcome;
    try {
      outcome =
          withInstanceReadLock(
              slot.getCategory(), slot.getInstanceName(), () -> slotService.driverSnapshot(slot));
    } catch (UnsupportedOperationException e) {

      RuntimeException translated = templateDistributionUnsupported(slot.getCategory(), e);
      self.getObject().snapshotAbortInTransaction(slotId, snapId, translated, startMillis);
      throw translated;
    } catch (RuntimeException e) {

      self.getObject().snapshotAbortInTransaction(slotId, snapId, e, startMillis);
      throw e;
    }
    SnapshotEntity snap =
        self.getObject()
            .snapshotFinalizeInTransaction(
                slotId, snapId, outcome.ref(), outcome.sizeBytes(), startMillis);
    return new Snapshot(
        snap.getSnapshotId(),
        snap.getSlotId(),
        snap.getCreatedAt(),
        snap.isAutoDeleteOnRelease(),

        snap.getSizeBytes(),
        snap.getCategory(),
        snap.getAgentId(),
        snap.getTenantId());
  }

  @Transactional
  public SlotSnapshotClaim snapshotClaimInTransaction(String slotId, boolean autoDeleteOnRelease) {
    SlotEntity slot = slotService.lockSlotOrThrow(slotId);
    Authz.checkSlotOwner(slot, AuthContext.get());
    SnapshotEntity snap = slotService.claimSnapshotting(slot, autoDeleteOnRelease);
    return new SlotSnapshotClaim(slot, snap);
  }

  @Transactional
  public SnapshotEntity snapshotFinalizeInTransaction(
      String slotId, String snapId, String ref, Long agentSizeBytes, long startMillis) {
    return slotService.finalizeSnapshot(slotId, snapId, ref, agentSizeBytes, startMillis);
  }

  @Transactional
  public void snapshotAbortInTransaction(
      String slotId, String snapId, RuntimeException cause, long startMillis) {
    slotService.abortSnapshot(slotId, snapId, cause, startMillis);
  }

  @Transactional(readOnly = true)
  public SlotEntity relayCheckConnect(String slotId, AuthContext.CurrentUser principal) {
    SlotEntity slot =
        slotService.findSlot(slotId).orElseThrow(() -> slotService.slotNotFound(slotId));
    if (principal.role() != UserRole.ROOT && !principal.userId().equals(slot.getOwner())) {
      throw new ForbiddenException(
          AuthErrorCode.FORBIDDEN, "slot " + slotId + " belongs to another user");
    }
    if (slot.getExpiresAt().isBefore(Instant.now())) {
      throw new BusinessException(
          SlotErrorCode.SLOT_TTL_EXPIRED,
          "slot " + slotId + " TTL expired, reclaim pending (retry after reclamation)");
    }
    slotService.requireStable(slotId, slot.getStatus());
    return slot;
  }

  @Transactional(readOnly = true)
  public SlotView relaySlotView(String slotId) {
    return relaySlotView(
        slotService
            .findSlot(slotId)
            .orElseThrow(
                () ->
                    new InternalErrorException(
                        SystemErrorCode.ILLEGAL_STATE,
                        "slot row vanished between checkConnect and view (returned concurrently?): "
                            + slotId)));
  }

  @Transactional(readOnly = true)
  public SlotView relaySlotView(SlotEntity slot) {
    String instanceName = slot.getInstanceName();
    if (instanceName == null) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "slot "
              + slot.getSlotId()
              + " has no bound instance (non-CDP or pre-instance-pool slot)");
    }
    InstanceEntity instance =
        instanceService
            .findInstance(slot.getCategory(), instanceName)
            .orElseThrow(
                () ->
                    new InternalErrorException(
                        SystemErrorCode.ILLEGAL_STATE,
                        "bound instance row missing for slot "
                            + slot.getSlotId()
                            + " (manually deleted from DB?): "
                            + instanceName));
    return new SlotView(
        slot.getSlotId(),
        slot.getCategory(),
        slot.getResourceName(),
        instanceName,
        instance.getEndpoint(),
        slot.getExpiresAt());
  }

  @Transactional(readOnly = true)
  public RelayAuthorization relayAuthorize(String slotId, AuthContext.CurrentUser principal) {
    SlotEntity slot = relayCheckConnect(slotId, principal);
    SlotView view = relaySlotView(slot);
    return new RelayAuthorization(
        view.slotId(),
        view.category(),
        view.contextId(),
        view.instanceName(),
        view.chromeHttpBase(),
        view.expiresAt(),
        principal.userId(),
        principal.username(),
        principal.role());
  }

  @Transactional(readOnly = true)
  public Set<String> relayAliveSlots(
      Collection<String> slotIds, AuthContext.CurrentUser principal) {
    Authz.requireAgentOrRoot(principal, "cdp-relay alive");
    return slotService.findAliveSlotIds(slotIds);
  }

  private RuntimeException provisioningFailure(RuntimeException driverFailure) {
    return new SlotProvisioningException(driverFailure).failure();
  }
}
