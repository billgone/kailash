/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.facade;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.ServiceUnavailableException;
import com.wxcount.kailash.engine.observability.KailashMetrics;
import com.wxcount.kailash.engine.placement.service.PlacementIdentity;
import com.wxcount.kailash.engine.placement.service.ProviderSnapshotGuard;
import com.wxcount.kailash.engine.pool.model.PgPoolResourceState;
import com.wxcount.kailash.engine.slot.SlotTimeoutProperties;
import com.wxcount.kailash.engine.slot.SlotWaitProperties;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import com.wxcount.kailash.engine.slot.repository.PgPoolResourceEntity;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.engine.slot.service.SlotService;
import com.wxcount.kailash.plugin.pg.PgSeedSpec;
import com.wxcount.kailash.plugin.pg.PgSlotSpec;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.dto.AcquireRequest;
import com.wxcount.kailash.sdk.dto.PoolSpec;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.dto.WhenFull;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SlotFacadePoolingPitTest {

  private static final PlacementIdentity IDENTITY = PlacementIdentity.PLATFORM;
  private static final ShellSpec SHELL = new ShellSpec("app", null, null, null, null, null);

  private SlotService slotService;
  private InstanceService instanceService;
  private PoolFacade poolFacade;
  private SlotFacade self;
  private SlotFacade facade;
  private InstanceEntity candidate;
  private PgPoolResourceEntity ready;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() {
    slotService = mock(SlotService.class);
    when(slotService.validateAcquireRequest(any(), any()))
        .thenAnswer(inv -> ((AcquireRequest) inv.getArgument(0)).spec());
    when(slotService.toSlot(any())).thenReturn(mock(Slot.class));
    instanceService = mock(InstanceService.class);
    poolFacade = mock(PoolFacade.class);
    self = mock(SlotFacade.class);
    ObjectFactory<SlotFacade> selfFactory = mock(ObjectFactory.class);
    when(selfFactory.getObject()).thenReturn(self);
    facade =
        new SlotFacade(
            slotService,
            instanceService,
            new SlotWaitProperties(),
            ignored -> {},
            selfFactory,
            mock(KailashMetrics.class),
            new SlotTimeoutProperties(),
            mock(ProviderSnapshotGuard.class));
    ReflectionTestUtils.setField(facade, "poolFacade", poolFacade);
    candidate = instance("pg-a");
    ready = new PgPoolResourceEntity();
    ready.setId("pool-a");
    ready.setInstanceName("pg-a");
    ready.setState(PgPoolResourceState.READY);
    AuthContext.set("owner", "test", UserRole.USER);
  }

  @AfterEach
  void tearDown() {
    AuthContext.clear();
  }

  @Test
  void claim_disabledServerRejectsExplicitAndFallsBackForImplicit() {
    when(poolFacade.isServerPoolEnabled()).thenReturn(false);
    assertThatThrownBy(
            () ->
                facade.acquireClaimInTransaction(
                    request(true, null, null), "owner", null, IDENTITY, 0L))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("服务端未启用 PostgreSQL 空资源池");
    SlotEntity slow = new SlotEntity();
    when(slotService.assembleSlowAllocating(any(), anyString(), any(), any(), any(), anyString()))
        .thenReturn(slow);
    assertThat(
            facade.acquireClaimInTransaction(
                request(null, null, null), "owner", null, IDENTITY, 0L))
        .isSameAs(slow);
  }

  @Test
  void claim_withoutCapableOrEligibleInstancesRejectsOnlyExplicitRequests() {
    when(poolFacade.isServerPoolEnabled()).thenReturn(true);
    when(instanceService.findInstances("postgresql")).thenReturn(List.of());
    assertThatThrownBy(
            () ->
                facade.acquireClaimInTransaction(
                    request(true, null, null), "owner", null, IDENTITY, 0L))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("没有 driver 声明 EMPTY_POOL");
    SlotEntity slow = new SlotEntity();
    when(slotService.assembleSlowAllocating(any(), anyString(), any(), any(), any(), anyString()))
        .thenReturn(slow);
    assertThat(
            facade.acquireClaimInTransaction(
                request(null, null, null), "owner", null, IDENTITY, 0L))
        .isSameAs(slow);

    candidate.setCapabilities(List.of("EMPTY_POOL"));
    when(instanceService.findInstances("postgresql")).thenReturn(List.of(candidate));
    when(poolFacade.isReadyForAllocation(candidate)).thenReturn(false);
    assertThatThrownBy(
            () ->
                facade.acquireClaimInTransaction(
                    request(true, null, null), "owner", null, IDENTITY, 0L))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("pool_empty_enabled");

    when(poolFacade.isPoolEligible(candidate)).thenReturn(true);
    assertThatThrownBy(
            () ->
                facade.acquireClaimInTransaction(
                    request(true, null, null), "owner", null, IDENTITY, 0L))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("初始预热尚未完成");
  }

  @Test
  void claim_readyHitReturnsStableSlotWithoutDriverIoAndRecordsHit() {
    enablePool();
    when(poolFacade.findReady("pg-a", "app", false)).thenReturn(List.of(ready));
    SlotEntity claimed = stableSlot();
    when(poolFacade.claimReadyAndCreateSlot(
            any(), anyString(), any(), eq(ready), eq(false), anyLong()))
        .thenReturn(claimed);

    assertThat(
            facade.acquireClaimInTransaction(
                request(true, null, null), "owner", null, IDENTITY, 0L))
        .isSameAs(claimed);
    verify(poolFacade).recordAcquire("hit");
    verify(slotService).validatePooledAgentWire(any(), eq("pg-a"));
    verify(slotService, never()).driverAcquire(any(), any());
  }

  @Test
  void claim_retriesReadyClaimTwiceThenRequestsColdStart() {
    enablePool();
    when(poolFacade.findReady("pg-a", "app", false)).thenReturn(List.of(ready));
    when(poolFacade.claimReadyAndCreateSlot(
            any(), anyString(), any(), eq(ready), eq(false), anyLong()))
        .thenReturn(null);

    assertThatThrownBy(
            () ->
                facade.acquireClaimInTransaction(
                    request(true, null, null), "owner", null, IDENTITY, 0L))
        .isInstanceOfSatisfying(
            InternalErrorException.class,
            e -> {
              assertThat(e.getArgs()).hasSize(1);
              assertThat(e.getArgs()[0]).isInstanceOf(PoolFacade.ColdStartRequired.class);
              var required = (PoolFacade.ColdStartRequired) e.getArgs()[0];
              assertThat(required.candidates())
                  .extracting(InstanceEntity::getName)
                  .containsExactly("pg-a");
              assertThat(required.shell()).isSameAs(SHELL);
            });
    verify(poolFacade, times(2))
        .claimReadyAndCreateSlot(any(), anyString(), any(), eq(ready), eq(false), anyLong());
    verify(poolFacade).recordAcquire("miss");
    assertThat(((ThreadLocal<?>) ReflectionTestUtils.getField(facade, "enteredPoolAttempt")).get())
        .isEqualTo(Boolean.TRUE);
  }

  @Test
  void claim_noCapacityIsRecordedAndRethrown() {
    enablePool();
    when(instanceService.rankPoolCandidates(eq("postgresql"), isNull(), eq(IDENTITY), any()))
        .thenThrow(new ServiceUnavailableException(SlotErrorCode.NO_CAPACITY, "full"));
    assertThatThrownBy(
            () ->
                facade.acquireClaimInTransaction(
                    request(true, null, null), "owner", null, IDENTITY, 0L))
        .isInstanceOf(ServiceUnavailableException.class);
    verify(poolFacade).recordAcquire("no_capacity");
  }

  @Test
  void acquire_coldStartUsesConversionClaimAndCompletesResult() {
    coldStartRequest();
    var claim = claim(candidate, ready, true);
    when(self.claimGroupConversionAttemptInTransaction(
            any(), anyString(), any(), eq(candidate), eq(SHELL), eq(false)))
        .thenReturn(claim);
    AcquireResult result = result(ready);
    when(poolFacade.executeColdStartClaim(eq(claim), any())).thenReturn(result);
    SlotEntity completed = stableSlot();
    when(self.completeColdStartAttemptInTransaction(
            eq(claim), eq(result), eq(false), anyLong(), eq(IDENTITY)))
        .thenReturn(completed);

    assertThat(facade.acquire(request(true, null, null))).isNotNull();
    verify(poolFacade, never())
        .claimColdStartAndCreatePlaceholder(any(), anyString(), any(), any(), any(), anyBoolean());
    verify(slotService).toSlot(completed);
  }

  @Test
  void acquire_groupClaimFailureFallsBackToColdStartOnSameCandidate() {
    coldStartRequest();
    var claim = claim(candidate, ready, false);
    when(self.claimGroupConversionAttemptInTransaction(
            any(), anyString(), any(), eq(candidate), eq(SHELL), eq(false)))
        .thenThrow(new DataIntegrityViolationException("not an idempotency collision"));
    when(self.claimColdStartAttemptInTransaction(
            any(), anyString(), any(), eq(candidate), eq(SHELL), eq(false)))
        .thenReturn(claim);
    AcquireResult result = result(ready);
    when(poolFacade.executeColdStartClaim(eq(claim), any())).thenReturn(result);
    doReturn(stableSlot())
        .when(self)
        .completeColdStartAttemptInTransaction(any(), any(), anyBoolean(), anyLong(), eq(IDENTITY));

    facade.acquire(request(true, "pool-key", new PgSeedSpec(List.of("select 1"))));
    verify(poolFacade).executeColdStartClaim(eq(claim), any());
    verify(self)
        .completeColdStartAttemptInTransaction(
            eq(claim), eq(result), eq(true), anyLong(), eq(IDENTITY));
  }

  @Test
  void acquire_coldStartCandidateFailuresTryNextCandidate() {
    coldStartRequest();
    InstanceEntity second = instance("pg-b");
    PgPoolResourceEntity secondReady = resource("pool-b", "pg-b");
    when(instanceService.rankPoolCandidates(eq("postgresql"), isNull(), eq(IDENTITY), any()))
        .thenReturn(new InstanceService.PoolPlacement(List.of(candidate, second), false));
    when(self.claimGroupConversionAttemptInTransaction(
            any(), anyString(), any(), eq(candidate), eq(SHELL), eq(false)))
        .thenThrow(new IllegalStateException("candidate unavailable"));
    var claim = claim(second, secondReady, false);
    when(self.claimGroupConversionAttemptInTransaction(
            any(), anyString(), any(), eq(second), eq(SHELL), eq(false)))
        .thenReturn(claim);
    AcquireResult result = result(secondReady);
    when(poolFacade.executeColdStartClaim(eq(claim), any())).thenReturn(result);
    when(self.completeColdStartAttemptInTransaction(
            eq(claim), eq(result), eq(false), anyLong(), eq(IDENTITY)))
        .thenReturn(stableSlot());

    facade.acquire(request(true, null, null));
    verify(self)
        .claimGroupConversionAttemptInTransaction(
            any(), anyString(), any(), eq(candidate), eq(SHELL), eq(false));
  }

  @Test
  void acquire_executeFailureWithoutKeyTriesNextCandidateButWithKeyFailsFast() {
    coldStartRequest();
    InstanceEntity second = instance("pg-b");
    when(instanceService.rankPoolCandidates(eq("postgresql"), isNull(), eq(IDENTITY), any()))
        .thenReturn(new InstanceService.PoolPlacement(List.of(candidate, second), false));
    var firstClaim = claim(candidate, ready, false);
    var secondClaim = claim(second, resource("pool-b", "pg-b"), false);
    when(self.claimColdStartAttemptInTransaction(
            any(), anyString(), any(), eq(candidate), eq(SHELL), eq(false)))
        .thenReturn(firstClaim);
    when(self.claimColdStartAttemptInTransaction(
            any(), anyString(), any(), eq(second), eq(SHELL), eq(false)))
        .thenReturn(secondClaim);
    RuntimeException failure = new IllegalStateException("prepare failed");
    when(poolFacade.executeColdStartClaim(eq(firstClaim), any())).thenThrow(failure);
    AcquireResult secondResult = result(secondClaim.resource());
    when(poolFacade.executeColdStartClaim(eq(secondClaim), any())).thenReturn(secondResult);
    when(self.completeColdStartAttemptInTransaction(
            eq(secondClaim), eq(secondResult), eq(false), anyLong(), eq(IDENTITY)))
        .thenReturn(stableSlot());

    facade.acquire(request(true, null, null));
    verify(poolFacade).failColdStartClaim(firstClaim, failure);
    verify(self)
        .completeColdStartAttemptInTransaction(
            eq(secondClaim), eq(secondResult), eq(false), anyLong(), eq(IDENTITY));
  }

  @Test
  void acquire_executeFailureWithKeyFailsFastWithoutTryingAnotherCandidate() {
    coldStartRequest();
    var claim = claim(candidate, ready, false);
    when(self.claimColdStartAttemptInTransaction(
            any(), anyString(), any(), eq(candidate), eq(SHELL), eq(false)))
        .thenReturn(claim);
    RuntimeException failure = new IllegalStateException("prepare failed");
    when(poolFacade.executeColdStartClaim(eq(claim), any())).thenThrow(failure);
    assertThatThrownBy(() -> facade.acquire(request(true, "pool-key", null))).isSameAs(failure);
    verify(poolFacade).failColdStartClaim(claim, failure);
  }

  @Test
  void acquire_staleCompletionWithoutKeyTriesNextCandidateButWithKeyFailsFast() {
    coldStartRequest();
    InstanceEntity second = instance("pg-b");
    when(instanceService.rankPoolCandidates(eq("postgresql"), isNull(), eq(IDENTITY), any()))
        .thenReturn(new InstanceService.PoolPlacement(List.of(candidate, second), false));
    var firstClaim = claim(candidate, ready, false);
    var secondClaim = claim(second, resource("pool-b", "pg-b"), false);
    when(self.claimColdStartAttemptInTransaction(
            any(), anyString(), any(), eq(candidate), eq(SHELL), eq(false)))
        .thenReturn(firstClaim);
    when(self.claimColdStartAttemptInTransaction(
            any(), anyString(), any(), eq(second), eq(SHELL), eq(false)))
        .thenReturn(secondClaim);
    AcquireResult firstResult = result(ready);
    AcquireResult secondResult = result(secondClaim.resource());
    when(poolFacade.executeColdStartClaim(eq(firstClaim), any())).thenReturn(firstResult);
    when(poolFacade.executeColdStartClaim(eq(secondClaim), any())).thenReturn(secondResult);
    when(self.completeColdStartAttemptInTransaction(
            eq(firstClaim), eq(firstResult), eq(false), anyLong(), eq(IDENTITY)))
        .thenReturn(null);
    when(self.completeColdStartAttemptInTransaction(
            eq(secondClaim), eq(secondResult), eq(false), anyLong(), eq(IDENTITY)))
        .thenReturn(stableSlot());

    facade.acquire(request(true, null, null));
    verify(self)
        .completeColdStartAttemptInTransaction(
            eq(secondClaim), eq(secondResult), eq(false), anyLong(), eq(IDENTITY));
  }

  @Test
  void acquire_staleCompletionWithKeyFailsFast() {
    coldStartRequest();
    var claim = claim(candidate, ready, false);
    when(self.claimColdStartAttemptInTransaction(
            any(), anyString(), any(), eq(candidate), eq(SHELL), eq(false)))
        .thenReturn(claim);
    AcquireResult result = result(ready);
    when(poolFacade.executeColdStartClaim(eq(claim), any())).thenReturn(result);
    doReturn(null)
        .when(self)
        .completeColdStartAttemptInTransaction(any(), any(), anyBoolean(), anyLong(), eq(IDENTITY));
    assertThatThrownBy(() -> facade.acquire(request(true, "pool-key", null)))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("pool preparation result is stale");
    verify(self)
        .completeColdStartAttemptInTransaction(
            eq(claim), eq(result), eq(false), anyLong(), eq(IDENTITY));
  }

  @Test
  void acquire_allCandidatesUnavailableMapsToNoCapacity() {
    coldStartRequest();
    when(self.claimGroupConversionAttemptInTransaction(
            any(), anyString(), any(), eq(candidate), eq(SHELL), eq(false)))
        .thenReturn(null);
    when(self.claimColdStartAttemptInTransaction(
            any(), anyString(), any(), eq(candidate), eq(SHELL), eq(false)))
        .thenReturn(null);
    assertThatThrownBy(() -> facade.acquire(request(true, null, null)))
        .isInstanceOfSatisfying(
            ServiceUnavailableException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.NO_CAPACITY));
  }

  @Test
  void acquire_completionFailureWithoutKeyIsRetriedOnNextCandidate() {
    coldStartRequest();
    InstanceEntity second = instance("pg-b");
    when(instanceService.rankPoolCandidates(eq("postgresql"), isNull(), eq(IDENTITY), any()))
        .thenReturn(new InstanceService.PoolPlacement(List.of(candidate, second), false));
    var firstClaim = claim(candidate, ready, false);
    var secondClaim = claim(second, resource("pool-b", "pg-b"), false);
    when(self.claimColdStartAttemptInTransaction(
            any(), anyString(), any(), eq(candidate), eq(SHELL), eq(false)))
        .thenReturn(firstClaim);
    when(self.claimColdStartAttemptInTransaction(
            any(), anyString(), any(), eq(second), eq(SHELL), eq(false)))
        .thenReturn(secondClaim);
    AcquireResult firstResult = result(ready);
    AcquireResult secondResult = result(secondClaim.resource());
    when(poolFacade.executeColdStartClaim(eq(firstClaim), any())).thenReturn(firstResult);
    when(poolFacade.executeColdStartClaim(eq(secondClaim), any())).thenReturn(secondResult);
    when(self.completeColdStartAttemptInTransaction(
            eq(firstClaim), eq(firstResult), eq(false), anyLong(), eq(IDENTITY)))
        .thenThrow(new IllegalStateException("completion failed"));
    when(self.completeColdStartAttemptInTransaction(
            eq(secondClaim), eq(secondResult), eq(false), anyLong(), eq(IDENTITY)))
        .thenReturn(stableSlot());

    facade.acquire(request(true, null, null));
    verify(self)
        .completeColdStartAttemptInTransaction(
            eq(secondClaim), eq(secondResult), eq(false), anyLong(), eq(IDENTITY));
  }

  @Test
  void coldStartTransactionLegsValidateCapacityAndWireBeforeDelegating() {
    AcquireRequest request = request(true, null, null);
    var groupClaim = claim(candidate, ready, true);
    when(poolFacade.claimGroupConversionAndCreatePlaceholder(
            request, "owner", IDENTITY, candidate, SHELL, false))
        .thenReturn(groupClaim);
    assertThat(
            facade.claimGroupConversionAttemptInTransaction(
                request, "owner", IDENTITY, candidate, SHELL, false))
        .isSameAs(groupClaim);

    var coldClaim = claim(candidate, ready, false);
    when(poolFacade.claimColdStartAndCreatePlaceholder(
            request, "owner", IDENTITY, candidate, SHELL, false))
        .thenReturn(coldClaim);
    assertThat(
            facade.claimColdStartAttemptInTransaction(
                request, "owner", IDENTITY, candidate, SHELL, false))
        .isSameAs(coldClaim);

    AcquireResult result = result(ready);
    SlotEntity completed = stableSlot();
    when(poolFacade.completeColdStartClaim(coldClaim, result, true, 12L, IDENTITY))
        .thenReturn(completed);
    assertThat(facade.completeColdStartAttemptInTransaction(coldClaim, result, true, 12L, IDENTITY))
        .isSameAs(completed);

    var order = org.mockito.Mockito.inOrder(slotService, poolFacade);
    order.verify(slotService).checkTotalCapacity("postgresql");
    order.verify(slotService).validatePooledAgentWire(request, "pg-a");
    order
        .verify(poolFacade)
        .claimGroupConversionAndCreatePlaceholder(
            request, "owner", IDENTITY, candidate, SHELL, false);
    order.verify(slotService).checkTotalCapacity("postgresql");
    order.verify(slotService).validatePooledAgentWire(request, "pg-a");
    order
        .verify(poolFacade)
        .claimColdStartAndCreatePlaceholder(request, "owner", IDENTITY, candidate, SHELL, false);
    order.verify(poolFacade).completeColdStartClaim(coldClaim, result, true, 12L, IDENTITY);
  }

  @Test
  void acquire_stablePooledClaimReturnsDirectlyWithoutDriverIo() {
    SlotEntity claimed = stableSlot();
    when(self.acquireClaimInTransaction(any(), anyString(), any(), any(), anyLong()))
        .thenReturn(claimed);

    assertThat(facade.acquire(request(true, null, null))).isNotNull();
    verify(slotService).toSlot(claimed);
    verify(slotService, never()).driverAcquire(any(), any());
  }

  @Test
  void claim_capabilityFilterExcludesInstancesWithoutEmptyPoolDeclaration() {
    enablePool();
    InstanceEntity incapable = instance("pg-incapable");
    when(instanceService.findInstances("postgresql")).thenReturn(List.of(candidate, incapable));

    assertThatThrownBy(
            () ->
                facade.acquireClaimInTransaction(
                    request(true, null, null), "owner", null, IDENTITY, 0L))
        .isInstanceOf(InternalErrorException.class);
    verify(instanceService)
        .rankPoolCandidates(
            eq("postgresql"),
            isNull(),
            eq(IDENTITY),
            org.mockito.ArgumentMatchers.argThat(
                rows -> rows.size() == 1 && rows.getFirst() == candidate));
    verify(slotService, never()).validatePooledAgentWire(any(), eq("pg-incapable"));
  }

  @Test
  void markRevokedProvisioningFailedInTransaction_returnsServiceVerdict() {
    when(slotService.markRevokedProvisioningFailed("slot-1")).thenReturn(true, false);
    assertThat(facade.markRevokedProvisioningFailedInTransaction("slot-1")).isTrue();
    assertThat(facade.markRevokedProvisioningFailedInTransaction("slot-1")).isFalse();
  }

  @Test
  void acquire_groupClaimIdempotencyCollisionReturnsExistingHit() {
    coldStartRequest();
    when(self.claimGroupConversionAttemptInTransaction(
            any(), anyString(), any(), eq(candidate), eq(SHELL), eq(false)))
        .thenThrow(new DataIntegrityViolationException("uk_ka_slot_idempotency_key"));
    stubIdempotentHit();

    assertThat(facade.acquire(request(true, "pool-key", null))).isNotNull();
    verify(slotService).dispatchIdempotentHit(eq("pool-key"), any(), any(), isNull());
  }

  @Test
  void acquire_coldClaimIdempotencyCollisionReturnsExistingHit() {
    coldStartRequest();
    when(self.claimColdStartAttemptInTransaction(
            any(), anyString(), any(), eq(candidate), eq(SHELL), eq(false)))
        .thenThrow(new DataIntegrityViolationException("ka_slot.idempotency_key"));
    stubIdempotentHit();

    assertThat(facade.acquire(request(true, "pool-key", null))).isNotNull();
  }

  @Test
  void acquire_completionIdempotencyCollisionReturnsExistingHit() {
    coldStartRequest();
    var claim = claim(candidate, ready, false);
    when(self.claimColdStartAttemptInTransaction(
            any(), anyString(), any(), eq(candidate), eq(SHELL), eq(false)))
        .thenReturn(claim);
    AcquireResult result = result(ready);
    when(poolFacade.executeColdStartClaim(eq(claim), any())).thenReturn(result);
    when(self.completeColdStartAttemptInTransaction(
            eq(claim), eq(result), eq(false), anyLong(), eq(IDENTITY)))
        .thenThrow(new DataIntegrityViolationException("uk_ka_slot_idempotency_key"));
    stubIdempotentHit();

    assertThat(facade.acquire(request(true, "pool-key", null))).isNotNull();
  }

  @Test
  void acquire_completionFailureWithKeyIsRethrown() {
    coldStartRequest();
    var claim = claim(candidate, ready, false);
    when(self.claimColdStartAttemptInTransaction(
            any(), anyString(), any(), eq(candidate), eq(SHELL), eq(false)))
        .thenReturn(claim);
    AcquireResult result = result(ready);
    when(poolFacade.executeColdStartClaim(eq(claim), any())).thenReturn(result);
    DataIntegrityViolationException collision =
        new DataIntegrityViolationException("other constraint");
    when(self.completeColdStartAttemptInTransaction(
            eq(claim), eq(result), eq(false), anyLong(), eq(IDENTITY)))
        .thenThrow(collision);

    assertThatThrownBy(() -> facade.acquire(request(true, "pool-key", null))).isSameAs(collision);
  }

  @Test
  void acquire_completionRuntimeFailureWithKeyIsRethrown() {
    coldStartRequest();
    var claim = claim(candidate, ready, false);
    when(self.claimColdStartAttemptInTransaction(
            any(), anyString(), any(), eq(candidate), eq(SHELL), eq(false)))
        .thenReturn(claim);
    AcquireResult result = result(ready);
    when(poolFacade.executeColdStartClaim(eq(claim), any())).thenReturn(result);
    IllegalStateException failure = new IllegalStateException("completion failed");
    when(self.completeColdStartAttemptInTransaction(
            eq(claim), eq(result), eq(false), anyLong(), eq(IDENTITY)))
        .thenThrow(failure);

    assertThatThrownBy(() -> facade.acquire(request(true, "pool-key", null))).isSameAs(failure);
  }

  private void stubIdempotentHit() {
    when(slotService.findIdempotentSlot(anyString(), anyString(), anyString()))
        .thenReturn(java.util.Optional.empty(), java.util.Optional.of(new SlotEntity()));
    when(slotService.dispatchIdempotentHit(anyString(), any(), any(), any()))
        .thenReturn(mock(Slot.class));
  }

  private void enablePool() {
    when(poolFacade.isServerPoolEnabled()).thenReturn(true);
    candidate.setCapabilities(List.of("EMPTY_POOL"));
    when(instanceService.findInstances("postgresql")).thenReturn(List.of(candidate));
    when(poolFacade.isReadyForAllocation(candidate)).thenReturn(true);
    when(instanceService.rankPoolCandidates(eq("postgresql"), isNull(), eq(IDENTITY), any()))
        .thenReturn(new InstanceService.PoolPlacement(List.of(candidate), false));
    when(slotService.shellSpecOf(any())).thenReturn(SHELL);
  }

  private void coldStartRequest() {
    enablePool();
    when(self.acquireClaimInTransaction(any(), anyString(), any(), any(), anyLong()))
        .thenAnswer(
            invocation -> {
              var required =
                  new PoolFacade.ColdStartRequired(
                      instanceService
                          .rankPoolCandidates("postgresql", null, IDENTITY, List.of(candidate))
                          .rankedTargets(),
                      SHELL,
                      false);
              throw new InternalErrorException(
                  SystemErrorCode.ILLEGAL_STATE,
                  "pool cold start required",
                  new Object[] {required});
            });
  }

  private static AcquireRequest request(Boolean explicit, String key, PgSeedSpec seed) {
    PgSlotSpec spec = new PgSlotSpec("app", seed);
    spec.setPool(new PoolSpec(explicit, explicit == null ? false : null));
    return new AcquireRequest(spec, null, WhenFull.FAIL_FAST, null, key);
  }

  private static InstanceEntity instance(String name) {
    InstanceEntity row = new InstanceEntity();
    row.setName(name);
    row.setCategory("postgresql");
    row.setHealthy(true);
    row.setCapacity(10);
    return row;
  }

  private static PgPoolResourceEntity resource(String id, String instance) {
    PgPoolResourceEntity row = new PgPoolResourceEntity();
    row.setId(id);
    row.setInstanceName(instance);
    row.setState(PgPoolResourceState.READY);
    return row;
  }

  private static PoolFacade.ColdStartClaim claim(
      InstanceEntity instance, PgPoolResourceEntity resource, boolean conversion) {
    return new PoolFacade.ColdStartClaim(resource, new SlotEntity(), conversion);
  }

  private static AcquireResult result(PgPoolResourceEntity resource) {
    return new AcquireResult(null, "kg_final", null, resource.getId(), 8L, 5L);
  }

  private static SlotEntity stableSlot() {
    SlotEntity slot = new SlotEntity();
    slot.setSlotId("slot-final");
    slot.setPoolResourceId("pool-a");
    slot.setStatus(SlotStatus.ALLOCATED);
    return slot;
  }
}
