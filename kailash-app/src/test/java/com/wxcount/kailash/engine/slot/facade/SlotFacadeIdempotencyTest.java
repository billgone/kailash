/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.facade;

import com.wxcount.common.exception.ConflictException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.common.exception.ServiceUnavailableException;
import com.wxcount.kailash.engine.observability.KailashMetrics;
import com.wxcount.kailash.engine.placement.service.ProviderSnapshotGuard;
import com.wxcount.kailash.engine.slot.EngineTestSlotSpec;
import com.wxcount.kailash.engine.slot.SlotTimeoutProperties;
import com.wxcount.kailash.engine.slot.SlotWaitProperties;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.engine.slot.service.SlotService;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.dto.AcquireRequest;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.dto.WhenFull;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectFactory;
import org.springframework.dao.DataIntegrityViolationException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SlotFacadeIdempotencyTest {

  private SlotService slotService;
  private SlotFacade selfFacade;
  private SlotFacade facade;
  private KailashMetrics metrics;

  @BeforeEach
  void setUp() {
    slotService = mock(SlotService.class);
    when(slotService.validateAcquireRequest(any(), any()))
        .thenAnswer(invocation -> ((AcquireRequest) invocation.getArgument(0)).spec());
    selfFacade = mock(SlotFacade.class);
    metrics = mock(KailashMetrics.class);
    SlotWaitProperties waitProperties = new SlotWaitProperties();
    waitProperties.setWaitTimeout(Duration.ofSeconds(5));
    waitProperties.setWaitPollInterval(Duration.ofMillis(1));
    @SuppressWarnings("unchecked")
    ObjectFactory<SlotFacade> self = mock(ObjectFactory.class);
    when(self.getObject()).thenReturn(selfFacade);
    facade =
        new SlotFacade(
            slotService,
            mock(InstanceService.class),
            waitProperties,
            mock(Sleeper.class),
            self,
            metrics,
            new SlotTimeoutProperties(),
            mock(ProviderSnapshotGuard.class));
    AuthContext.set("u1", "idem-runner", UserRole.USER);
  }

  @AfterEach
  void tearDown() {
    AuthContext.clear();
  }

  private static Slot hitSlot() {
    return new Slot(
        "slot-hit-1",
        "engine-test",
        "res",
        null,
        null,
        null,
        SlotStatus.PROVISIONED,
        Instant.now().plusSeconds(600),
        null,
        null,
        null,
        null);
  }

  private static SlotEntity hitRow() {
    SlotEntity e = new SlotEntity();
    e.setSlotId("slot-hit-1");
    e.setCategory("engine-test");
    e.setStatus(SlotStatus.PROVISIONED);
    e.setExpiresAt(Instant.now().plusSeconds(600));
    e.setSpec(new EngineTestSlotSpec("idx-1", null));
    return e;
  }

  private static SlotEntity claimedRow() {
    SlotEntity claimed = mock(SlotEntity.class);
    when(claimed.getSlotId()).thenReturn("slot-new-1");
    when(claimed.getCategory()).thenReturn("engine-test");
    when(claimed.getInstanceName()).thenReturn(null);
    return claimed;
  }

  private static DataIntegrityViolationException idemDive() {
    return new DataIntegrityViolationException(
        "UNIQUE constraint failed: ka_slot.owner, ka_slot.category, ka_slot.idempotency_key");
  }

  private static DataIntegrityViolationException dataTooLongDive() {
    return new DataIntegrityViolationException(
        "Data too long for column 'idempotency_key' at row 1");
  }

  private Slot stubSuccessfulPath() {
    Slot expected = hitSlot();

    SlotEntity claimed = claimedRow();
    when(selfFacade.acquireClaimInTransaction(any(), anyString(), any(), any(), anyLong()))
        .thenReturn(claimed);
    when(selfFacade.acquireFinalizeInTransaction(
            eq("slot-new-1"), any(), eq(false), isNull(), anyLong(), any()))
        .thenReturn(expected);
    return expected;
  }

  @Test
  @DisplayName("预检查先于快照校验：带已删除 snapshotId 的重试仍返回既有 slot")
  void precheckBeforeSnapshotResolution() {

    when(slotService.findSnapshotOrThrow(any()))
        .thenThrow(new NotFoundException(SlotErrorCode.SNAPSHOT_NOT_FOUND, "snapshot not found"));
    when(slotService.findIdempotentSlot("u1", "engine-test", "k"))
        .thenReturn(Optional.of(hitRow()));
    Slot expected = hitSlot();
    when(slotService.dispatchIdempotentHit(eq("k"), any(), any(), eq("snap-gone")))
        .thenReturn(expected);

    Slot out =
        facade.acquire(
            new AcquireRequest(
                new EngineTestSlotSpec("idx-1", null), "snap-gone", WhenFull.FAIL_FAST, null, "k"));

    assertThat(out).isSameAs(expected);

    verify(slotService, never()).findSnapshotOrThrow(any());
    verify(selfFacade, never())
        .acquireClaimInTransaction(any(), anyString(), any(), any(), anyLong());
    verify(metrics).incrementIdempotentHit();
  }

  @Test
  @DisplayName("撞约束 a：claim 腿抛幂等 DIVE → 重查命中 → 分流返回；碰撞计数留痕")
  void collisionProtocolRecheckHitsStableRow() {
    when(selfFacade.acquireClaimInTransaction(any(), anyString(), any(), any(), anyLong()))
        .thenThrow(idemDive());
    when(slotService.findIdempotentSlot("u1", "engine-test", "k"))
        .thenReturn(Optional.empty())
        .thenReturn(Optional.of(hitRow()));
    Slot expected = hitSlot();
    when(slotService.dispatchIdempotentHit(eq("k"), any(), any(), isNull())).thenReturn(expected);

    Slot out = facade.acquire(keyedRequest());

    assertThat(out).isSameAs(expected);
    verify(metrics).incrementIdempotencyCollision();
    verify(metrics).incrementIdempotentHit();
    verify(selfFacade, times(1))
        .acquireClaimInTransaction(any(), anyString(), any(), any(), anyLong());
  }

  @Test
  @DisplayName("撞约束 b：claim 腿抛 Data too long DIVE → 原样上抛（不走碰撞协议、不计数）")
  void collisionProtocolNonIdempotentDivePropagates() {
    DataIntegrityViolationException dive = dataTooLongDive();
    when(selfFacade.acquireClaimInTransaction(any(), anyString(), any(), any(), anyLong()))
        .thenThrow(dive);
    when(slotService.findIdempotentSlot("u1", "engine-test", "k")).thenReturn(Optional.empty());

    assertThatThrownBy(() -> facade.acquire(keyedRequest())).isSameAs(dive);
    verify(metrics, never()).incrementIdempotencyCollision();

    verify(slotService, times(1)).findIdempotentSlot("u1", "engine-test", "k");
    verify(selfFacade, times(1))
        .acquireClaimInTransaction(any(), anyString(), any(), any(), anyLong());
  }

  @Test
  @DisplayName("撞约束 c：重试一次后再撞 → 重查仍空 → 409 SLOT_TRANSITIONAL（永不 500）")
  void collisionProtocolRetryThenStillCollidingYields409() {
    when(selfFacade.acquireClaimInTransaction(any(), anyString(), any(), any(), anyLong()))
        .thenThrow(idemDive())
        .thenThrow(idemDive());
    when(slotService.findIdempotentSlot("u1", "engine-test", "k"))
        .thenReturn(Optional.empty());

    assertThatThrownBy(() -> facade.acquire(keyedRequest()))
        .isInstanceOf(ConflictException.class)
        .hasMessageContaining("k")
        .hasMessageContaining("retry later")
        .extracting("errorCode")
        .isEqualTo(SlotErrorCode.SLOT_TRANSITIONAL);

    verify(metrics, times(2)).incrementIdempotencyCollision();
    verify(selfFacade, times(2))
        .acquireClaimInTransaction(any(), anyString(), any(), any(), anyLong());
  }

  @Test
  @DisplayName("D1：REST 路径计时——acquireWithWait 出口 finally 记录 kailash.slot.acquire；acquire() 不双计")
  void acquireTimingMovedToAcquireWithWait() {
    Slot expected = stubSuccessfulPath();

    Slot viaRest = facade.acquireWithWait(keyedRequest(), "u1");
    assertThat(viaRest).isSameAs(expected);
    verify(metrics, times(1)).recordAcquire(anyLong());

    Slot viaMcp = facade.acquire(keyedRequest());
    assertThat(viaMcp).isSameAs(expected);
    verify(metrics, times(2)).recordAcquire(anyLong());
  }

  @Test
  @DisplayName("WAIT：每个 attempt 重跑预检查；NO_CAPACITY 不占键（异常在 save 之前，结构保证）")
  void waitModeReRunsPrecheckPerAttempt() {

    Slot expected = stubSuccessfulPath();
    SlotEntity claimed = claimedRow();
    when(selfFacade.acquireClaimInTransaction(any(), anyString(), any(), any(), anyLong()))
        .thenThrow(noCapacity())
        .thenThrow(noCapacity())
        .thenReturn(claimed);
    Slot noKey =
        facade.acquire(
            new AcquireRequest(
                new EngineTestSlotSpec("idx-1", null), null, WhenFull.WAIT, null, null));
    assertThat(noKey).isSameAs(expected);
    verify(slotService, never()).findIdempotentSlot(anyString(), anyString(), anyString());
    verify(selfFacade, times(3))
        .acquireClaimInTransaction(any(), anyString(), any(), any(), anyLong());

    SlotEntity claimed2 = claimedRow();
    when(selfFacade.acquireClaimInTransaction(any(), anyString(), any(), any(), anyLong()))
        .thenThrow(noCapacity())
        .thenThrow(noCapacity())
        .thenReturn(claimed2);
    when(slotService.findIdempotentSlot("u1", "engine-test", "k")).thenReturn(Optional.empty());
    Slot withKey =
        facade.acquire(
            new AcquireRequest(
                new EngineTestSlotSpec("idx-1", null), null, WhenFull.WAIT, null, "k"));
    assertThat(withKey).isSameAs(expected);
    verify(slotService, times(3)).findIdempotentSlot("u1", "engine-test", "k");
    verify(selfFacade, times(6))
        .acquireClaimInTransaction(any(), anyString(), any(), any(), anyLong());
  }

  private static AcquireRequest keyedRequest() {
    return new AcquireRequest(
        new EngineTestSlotSpec("idx-1", null), null, WhenFull.FAIL_FAST, null, "k");
  }

  private static ServiceUnavailableException noCapacity() {
    return new ServiceUnavailableException(SlotErrorCode.NO_CAPACITY, "capacity full");
  }
}
