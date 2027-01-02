/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.facade;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.ConflictException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.common.exception.SystemException;
import com.wxcount.kailash.engine.observability.KailashMetrics;
import com.wxcount.kailash.engine.placement.service.ProviderSnapshotGuard;
import com.wxcount.kailash.engine.slot.EngineTestSlotSpec;
import com.wxcount.kailash.engine.slot.SlotTimeoutProperties;
import com.wxcount.kailash.engine.slot.SlotWaitProperties;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.engine.slot.repository.SnapshotEntity;
import com.wxcount.kailash.engine.slot.service.SlotService;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.dto.AcquireRequest;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.dto.Snapshot;
import com.wxcount.kailash.sdk.dto.SnapshotCreateRequest;
import com.wxcount.kailash.sdk.dto.WhenFull;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.time.Instant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SlotFacadeOrchestrationPitTest {

  private static final String OWNER_ID = "u2";
  private static final String SLOT_ID = "slot-aff-1";
  private static final String SNAP_ID = "snap-1";

  private SlotService slotService;
  private SlotFacade self;
  private Sleeper sleeper;
  private SlotFacade facade;

  private Logger facadeLogger;
  private ListAppender<ILoggingEvent> logEvents;
  private Level originalLevel;

  @BeforeEach
  void setUp() {
    slotService = mock(SlotService.class);
    when(slotService.validateAcquireRequest(any(), any()))
        .thenAnswer(invocation -> ((AcquireRequest) invocation.getArgument(0)).spec());
    self = mock(SlotFacade.class);
    sleeper = mock(Sleeper.class);
    @SuppressWarnings("unchecked")
    ObjectFactory<SlotFacade> selfFactory = mock(ObjectFactory.class);
    when(selfFactory.getObject()).thenReturn(self);
    facade =
        spy(
            new SlotFacade(
                slotService,
                mock(InstanceService.class),
                new SlotWaitProperties(),
                sleeper,
                selfFactory,
                mock(KailashMetrics.class),
                new SlotTimeoutProperties(),
                org.mockito.Mockito.mock(ProviderSnapshotGuard.class)));
    AuthContext.set(OWNER_ID, "it-runner", UserRole.USER);
    facadeLogger = (Logger) LoggerFactory.getLogger(SlotFacade.class);
    originalLevel = facadeLogger.getLevel();
    facadeLogger.setLevel(Level.DEBUG);
    logEvents = new ListAppender<>();
    logEvents.start();
    facadeLogger.addAppender(logEvents);
  }

  @AfterEach
  void tearDown() {
    facadeLogger.detachAppender(logEvents);
    facadeLogger.setLevel(originalLevel);
    AuthContext.clear();
  }

  private static SnapshotEntity snapshot(String owner, String ref, String category) {
    SnapshotEntity snap = new SnapshotEntity();
    snap.setSnapshotId(SNAP_ID);
    snap.setSlotId(SLOT_ID);
    snap.setOwner(owner);
    snap.setSnapshotRef(ref);
    snap.setCategory(category);
    snap.setSourceInstanceName("pg-agent-1");
    snap.setAgentId("agent-1");
    snap.setCreatedAt(Instant.now());
    return snap;
  }

  private static AcquireRequest acquireWithSnapshot(String snapshotId) {
    EngineTestSlotSpec spec = new EngineTestSlotSpec("idx-aff", null);
    return new AcquireRequest(spec, snapshotId, WhenFull.FAIL_FAST);
  }

  @Test
  @DisplayName("acquire-with-snapshot non-owner: 404 SNAPSHOT_NOT_FOUND (anti-enumeration)")
  void acquire_snapshotNonOwner_notFound() {
    when(slotService.findSnapshotOrThrow(SNAP_ID))
        .thenReturn(snapshot("someone-else", "ref-1", "engine-test"));

    assertThatThrownBy(() -> facade.acquire(acquireWithSnapshot(SNAP_ID)))
        .isInstanceOfSatisfying(
            NotFoundException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SNAPSHOT_NOT_FOUND));
  }

  @Test
  @DisplayName("acquire-with-snapshot PENDING row: 409 SLOT_TRANSITIONAL")
  void acquire_snapshotPending_conflict() {
    when(slotService.findSnapshotOrThrow(SNAP_ID))
        .thenReturn(snapshot(OWNER_ID, null, "engine-test"));

    assertThatThrownBy(() -> facade.acquire(acquireWithSnapshot(SNAP_ID)))
        .isInstanceOfSatisfying(
            ConflictException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SLOT_TRANSITIONAL));
  }

  @Test
  @DisplayName("acquire-with-snapshot category mismatch: 400 SPEC_FIELD_INVALID")
  void acquire_snapshotCategoryMismatch_badRequest() {
    when(slotService.findSnapshotOrThrow(SNAP_ID))
        .thenReturn(snapshot(OWNER_ID, "ref-1", "chrome"));

    assertThatThrownBy(() -> facade.acquire(acquireWithSnapshot(SNAP_ID)))
        .isInstanceOfSatisfying(
            BadRequestException.class,
            e -> assertThat(e.getMessage()).contains("does not match spec category"));
  }

  @Test
  @DisplayName(
      "acquire-with-snapshot happy: ref into driver IO, snapshot affinity into claim, seeded=true")
  void acquire_snapshotHappy_affinityAndRefResolved() {
    when(slotService.findSnapshotOrThrow(SNAP_ID))
        .thenReturn(snapshot(OWNER_ID, "ref-1", "engine-test"));
    SlotEntity claimed = mock(SlotEntity.class);
    when(claimed.getSlotId()).thenReturn(SLOT_ID);
    when(self.acquireClaimInTransaction(any(), anyString(), any(), any(), anyLong()))
        .thenReturn(claimed);
    when(slotService.driverAcquire(eq(claimed), eq("ref-1")))
        .thenReturn(new com.wxcount.kailash.sdk.driver.AcquireResult(null, "final-name"));
    when(self.acquireFinalizeInTransaction(
            eq(SLOT_ID), any(), eq(true), eq(SNAP_ID), anyLong(), any()))
        .thenReturn(mock(com.wxcount.kailash.sdk.dto.Slot.class));

    facade.acquire(acquireWithSnapshot(SNAP_ID));

    ArgumentCaptor<InstanceService.SnapshotAffinity> affinity =
        ArgumentCaptor.forClass(InstanceService.SnapshotAffinity.class);
    verify(self)
        .acquireClaimInTransaction(
            any(AcquireRequest.class), eq(OWNER_ID), affinity.capture(), any(), anyLong());
    assertThat(affinity.getValue().sourceInstanceName()).isEqualTo("pg-agent-1");
    assertThat(affinity.getValue().agentId()).isEqualTo("agent-1");
    verify(slotService).driverAcquire(claimed, "ref-1");
  }

  @Test
  @DisplayName("acquire-with-snapshot UOE: translated to 501 SystemException, abort leg still runs")
  void acquire_snapshotUoe_translatedAndAborted() {
    when(slotService.findSnapshotOrThrow(SNAP_ID))
        .thenReturn(snapshot(OWNER_ID, "ref-1", "engine-test"));
    SlotEntity claimed = mock(SlotEntity.class);
    when(claimed.getSlotId()).thenReturn(SLOT_ID);
    when(self.acquireClaimInTransaction(any(), anyString(), any(), any(), anyLong()))
        .thenReturn(claimed);
    UnsupportedOperationException uoe =
        new UnsupportedOperationException("template distribution not supported");
    when(slotService.driverAcquire(eq(claimed), eq("ref-1"))).thenThrow(uoe);

    assertThatThrownBy(() -> facade.acquire(acquireWithSnapshot(SNAP_ID)))
        .isInstanceOfSatisfying(
            SystemException.class,
            e -> {
              assertThat(e.getErrorCode())
                  .isEqualTo(SlotErrorCode.TEMPLATE_DISTRIBUTION_UNSUPPORTED);
              assertThat(e.getMessage()).contains("engine-test");
            });

    verify(slotService).driverDeprovision(claimed);
    verify(self)
        .acquireAbortInTransaction(
            eq(claimed),
            any(RuntimeException.class),
            anyLong(),
            org.mockito.ArgumentMatchers.anyBoolean());
  }

  @Test
  @DisplayName(
      "acquire-with-snapshot UOE at claim leg: translated to 501, no abort leg (no row yet)")
  void acquire_claimLegUoe_translatedWithoutAbort() {
    when(slotService.findSnapshotOrThrow(SNAP_ID))
        .thenReturn(snapshot(OWNER_ID, "ref-1", "engine-test"));
    UnsupportedOperationException uoe =
        new UnsupportedOperationException("template distribution not supported");
    when(self.acquireClaimInTransaction(any(), anyString(), any(), any(), anyLong()))
        .thenThrow(uoe);

    assertThatThrownBy(() -> facade.acquire(acquireWithSnapshot(SNAP_ID)))
        .isInstanceOfSatisfying(
            SystemException.class,
            e -> {
              assertThat(e.getErrorCode())
                  .isEqualTo(SlotErrorCode.TEMPLATE_DISTRIBUTION_UNSUPPORTED);
              assertThat(e.getMessage()).contains("engine-test");
            });

    verify(slotService, never()).driverDeprovision(any());
    verify(self, never())
        .acquireAbortInTransaction(
            any(), any(), anyLong(), org.mockito.ArgumentMatchers.anyBoolean());
  }

  @Test
  @DisplayName("bare acquire UOE at claim leg: propagates untranslated")
  void acquire_bareClaimLegUoe_propagatesUntranslated() {
    UnsupportedOperationException uoe = new UnsupportedOperationException("non-empty seed UOE");
    when(self.acquireClaimInTransaction(any(), anyString(), any(), any(), anyLong()))
        .thenThrow(uoe);

    assertThatThrownBy(
            () -> facade.acquire(new AcquireRequest(new EngineTestSlotSpec("idx-aff", null))))
        .isInstanceOf(UnsupportedOperationException.class);
  }

  @Test
  @DisplayName("bare acquire claim internal error: propagates unchanged")
  void acquire_bareClaimInternalError_propagatesUnchanged() {
    InternalErrorException failure =
        new InternalErrorException(
            com.wxcount.common.error.SystemErrorCode.ILLEGAL_STATE, "claim failed");
    when(self.acquireClaimInTransaction(any(), anyString(), any(), any(), anyLong()))
        .thenThrow(failure);

    assertThatThrownBy(
            () -> facade.acquire(new AcquireRequest(new EngineTestSlotSpec("idx-aff", null))))
        .isSameAs(failure);
  }

  @Test
  @DisplayName("bare acquire driver UOE: propagates unchanged and still aborts")
  void acquire_bareDriverUoe_propagatesAndAborts() {
    SlotEntity claimed = mock(SlotEntity.class);
    when(claimed.getSlotId()).thenReturn(SLOT_ID);
    when(claimed.getCategory()).thenReturn("engine-test");
    when(self.acquireClaimInTransaction(any(), anyString(), any(), any(), anyLong()))
        .thenReturn(claimed);
    UnsupportedOperationException failure =
        new UnsupportedOperationException("bare driver failure");
    when(slotService.driverAcquire(eq(claimed), isNull())).thenThrow(failure);

    assertThatThrownBy(
            () -> facade.acquire(new AcquireRequest(new EngineTestSlotSpec("idx-aff", null))))
        .isSameAs(failure);
    verify(slotService).driverDeprovision(claimed);
    verify(self)
        .acquireAbortInTransaction(
            eq(claimed), eq(failure), anyLong(), org.mockito.ArgumentMatchers.anyBoolean());
  }

  @Test
  @DisplayName("snapshot without body: claim leg invoked with autoDeleteOnRelease=true")
  void snapshot_nullBody_claimsBaselineAutoDelete() {
    SlotEntity slot = mock(SlotEntity.class);
    SnapshotEntity pending = mock(SnapshotEntity.class);
    when(pending.getSnapshotId()).thenReturn(SNAP_ID);
    when(self.snapshotClaimInTransaction(SLOT_ID, true))
        .thenReturn(new SlotSnapshotClaim(slot, pending));
    when(slotService.driverSnapshot(slot))
        .thenReturn(new SlotService.SnapshotOutcome("ref-1", null));
    SnapshotEntity finalized = mock(SnapshotEntity.class);
    when(finalized.getSnapshotId()).thenReturn(SNAP_ID);
    when(finalized.getSlotId()).thenReturn(SLOT_ID);
    when(finalized.getCreatedAt()).thenReturn(Instant.now());
    when(finalized.isAutoDeleteOnRelease()).thenReturn(true);
    when(self.snapshotFinalizeInTransaction(
            eq(SLOT_ID), eq(SNAP_ID), eq("ref-1"), isNull(), anyLong()))
        .thenReturn(finalized);

    Snapshot out = facade.snapshot(SLOT_ID, null);

    assertThat(out.snapshotId()).isEqualTo(SNAP_ID);
    assertThat(out.autoDeleteOnRelease()).isTrue();
    verify(facade).withInstanceReadLock(isNull(), isNull(), any(java.util.function.Supplier.class));
  }

  @Test
  @DisplayName("provision driver IO: wrapped by the per-instance read lock")
  void provision_driverIo_usesInstanceReadLock() {
    SlotEntity slot = new SlotEntity();
    slot.setSlotId(SLOT_ID);
    slot.setCategory("mysql");
    slot.setInstanceName("mysql-1");
    when(self.provisionClaimInTransaction(eq(SLOT_ID), isNull(), any())).thenReturn(slot);

    facade.provision(SLOT_ID, null);

    verify(facade).withInstanceReadLock(eq("mysql"), eq("mysql-1"), any(Runnable.class));
    verify(slotService).driverProvision(slot, null);
    verify(self).provisionFinalizeInTransaction(eq(SLOT_ID), isNull(), anyLong());
  }

  @Test
  @DisplayName("snapshot with explicit opt-out body: claim leg invoked with false")
  void snapshot_optOutBody_claimsTemplateAutoDelete() {
    SlotEntity slot = mock(SlotEntity.class);
    SnapshotEntity pending = mock(SnapshotEntity.class);
    when(pending.getSnapshotId()).thenReturn(SNAP_ID);
    when(self.snapshotClaimInTransaction(SLOT_ID, false))
        .thenReturn(new SlotSnapshotClaim(slot, pending));
    when(slotService.driverSnapshot(slot))
        .thenReturn(new SlotService.SnapshotOutcome("ref-1", null));
    SnapshotEntity finalized = mock(SnapshotEntity.class);
    when(finalized.getSnapshotId()).thenReturn(SNAP_ID);
    when(finalized.getSlotId()).thenReturn(SLOT_ID);
    when(finalized.getCreatedAt()).thenReturn(Instant.now());
    when(finalized.isAutoDeleteOnRelease()).thenReturn(false);
    when(self.snapshotFinalizeInTransaction(
            eq(SLOT_ID), eq(SNAP_ID), eq("ref-1"), isNull(), anyLong()))
        .thenReturn(finalized);

    Snapshot out = facade.snapshot(SLOT_ID, new SnapshotCreateRequest(false));

    assertThat(out.autoDeleteOnRelease()).isFalse();
  }

  @Test
  @DisplayName("snapshot UOE: translated 501 + abort leg deletes PENDING row")
  void snapshot_uoe_translatedAndAborted() {
    SlotEntity slot = mock(SlotEntity.class);
    when(slot.getCategory()).thenReturn("engine-test");
    SnapshotEntity pending = mock(SnapshotEntity.class);
    when(pending.getSnapshotId()).thenReturn(SNAP_ID);
    when(self.snapshotClaimInTransaction(eq(SLOT_ID), anyBoolean()))
        .thenReturn(new SlotSnapshotClaim(slot, pending));
    UnsupportedOperationException uoe = new UnsupportedOperationException("no snapshots");
    when(slotService.driverSnapshot(slot)).thenThrow(uoe);

    assertThatThrownBy(() -> facade.snapshot(SLOT_ID, SnapshotCreateRequest.DEFAULT))
        .isInstanceOfSatisfying(
            SystemException.class,
            e -> {
              assertThat(e.getErrorCode())
                  .isEqualTo(SlotErrorCode.TEMPLATE_DISTRIBUTION_UNSUPPORTED);
              assertThat(e.getMessage()).contains("engine-test");
            });
    verify(self)
        .snapshotAbortInTransaction(
            eq(SLOT_ID), eq(SNAP_ID), any(RuntimeException.class), anyLong());
  }

  @Test
  @DisplayName(
      "release claim retry: succeeds on the last allowed attempt (upper boundary inclusive)")
  void release_claimSucceedsOnLastAttempt() {
    SlotEntity slot = mock(SlotEntity.class);
    ConflictException transitional =
        new ConflictException(SlotErrorCode.SLOT_TRANSITIONAL, "in flight");
    when(self.releaseClaimInTransaction(SLOT_ID))
        .thenThrow(transitional)
        .thenThrow(transitional)
        .thenReturn(slot);

    facade.release(SLOT_ID);

    verify(self, times(3)).releaseClaimInTransaction(SLOT_ID);
    verify(self).releaseFinalizeInTransaction(eq(SLOT_ID), any(), anyLong());
  }

  @Test
  @DisplayName(
      "release claim retry exhausted: 409 SLOT_TRANSITIONAL, backoff slept exactly attempts-1"
          + " times")
  void release_claimRetryExhausted_backoffCount() throws Exception {
    ConflictException transitional =
        new ConflictException(SlotErrorCode.SLOT_TRANSITIONAL, "in flight");
    when(self.releaseClaimInTransaction(SLOT_ID)).thenThrow(transitional);

    assertThatThrownBy(() -> facade.release(SLOT_ID))
        .isInstanceOfSatisfying(
            ConflictException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SLOT_TRANSITIONAL));

    verify(sleeper, times(2)).sleep(new SlotTimeoutProperties().getClaimRetryBackoff());
  }

  @Test
  @DisplayName("release claim non-transitional conflict: propagates immediately without retry")
  void release_claimNonTransitionalConflict_propagatesWithoutRetry() throws Exception {
    ConflictException failure =
        new ConflictException(SlotErrorCode.SLOT_STATE_CONFLICT, "bad state");
    when(self.releaseClaimInTransaction(SLOT_ID)).thenThrow(failure);

    assertThatThrownBy(() -> facade.release(SLOT_ID)).isSameAs(failure);
    verify(self, times(1)).releaseClaimInTransaction(SLOT_ID);
    verify(sleeper, never()).sleep(new SlotTimeoutProperties().getClaimRetryBackoff());
  }

  @Test
  @DisplayName("reconcile claim success: returns true, no debug skip log")
  void reconcileClaim_claimed_trueNoDebugLog() {
    when(slotService.claimStuckSlot(SLOT_ID, SlotStatus.ALLOCATING)).thenReturn(true);

    assertThat(facade.reconcileClaimInTransaction(SLOT_ID, SlotStatus.ALLOCATING)).isTrue();

    assertThat(logEvents.list)
        .noneMatch(e -> e.getFormattedMessage().contains("already claimed or transitioned"));
  }

  @Test
  @DisplayName("reconcile claim lost: returns false with debug skip log")
  void reconcileClaim_notClaimed_falseWithDebugLog() {
    when(slotService.claimStuckSlot(SLOT_ID, SlotStatus.SNAPSHOTTING)).thenReturn(false);

    assertThat(facade.reconcileClaimInTransaction(SLOT_ID, SlotStatus.SNAPSHOTTING)).isFalse();

    assertThat(logEvents.list)
        .anySatisfy(
            e -> {
              assertThat(e.getLevel()).isEqualTo(Level.DEBUG);
              assertThat(e.getFormattedMessage())
                  .contains("already claimed or transitioned")
                  .contains(SLOT_ID);
            });
  }

  @Test
  @DisplayName("reconcile snapshotting leg: deleted-pending count passed through")
  void reconcileSnapshotting_delegatedCount() {
    when(slotService.reconcileSnapshotting(SLOT_ID)).thenReturn(1);

    assertThat(facade.reconcileSnapshottingInTransaction(SLOT_ID)).isOne();
  }
}
