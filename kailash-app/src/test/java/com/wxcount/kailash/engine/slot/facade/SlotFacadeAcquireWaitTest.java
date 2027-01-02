/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.facade;

import com.wxcount.common.exception.BadRequestException;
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
import com.wxcount.kailash.sdk.dto.WhenFull;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SlotFacadeAcquireWaitTest {

  private SlotService slotService;
  private SlotFacade selfFacade;
  private Sleeper sleeper;
  private SlotFacade facade;

  @BeforeEach
  void setUp() {
    slotService = mock(SlotService.class);
    when(slotService.validateAcquireRequest(any(), any()))
        .thenAnswer(invocation -> ((AcquireRequest) invocation.getArgument(0)).spec());
    selfFacade = mock(SlotFacade.class);
    sleeper = mock(Sleeper.class);
    SlotWaitProperties waitProperties = new SlotWaitProperties();
    waitProperties.setWaitTimeout(Duration.ofMillis(50));
    waitProperties.setWaitPollInterval(Duration.ofMillis(5));
    @SuppressWarnings("unchecked")
    ObjectFactory<SlotFacade> self = mock(ObjectFactory.class);
    when(self.getObject()).thenReturn(selfFacade);
    facade =
        new SlotFacade(
            slotService,
            mock(InstanceService.class),
            waitProperties,
            sleeper,
            self,
            mock(KailashMetrics.class),
            new SlotTimeoutProperties(),
            org.mockito.Mockito.mock(ProviderSnapshotGuard.class));
    AuthContext.set("1", "e2e-runner", UserRole.USER);
  }

  @AfterEach
  void tearDown() {
    AuthContext.clear();
  }

  private static ServiceUnavailableException noCapacity() {
    return new ServiceUnavailableException(SlotErrorCode.NO_CAPACITY, "capacity full");
  }

  @Test
  void acquire_nullSpecFailsValidationBeforePoolDispatch() {
    SlotService validatingService = mock(SlotService.class);
    InstanceService instanceService = mock(InstanceService.class);
    BadRequestException expected =
        new BadRequestException(
            SlotErrorCode.SPEC_FIELD_INVALID, "acquire request must contain spec");
    when(validatingService.validateAcquireRequest(any(), any())).thenThrow(expected);
    AtomicReference<SlotFacade> realSelf = new AtomicReference<>();
    @SuppressWarnings("unchecked")
    ObjectFactory<SlotFacade> self = mock(ObjectFactory.class);
    when(self.getObject()).thenAnswer(invocation -> realSelf.get());
    SlotFacade realFacade =
        new SlotFacade(
            validatingService,
            instanceService,
            new SlotWaitProperties(),
            mock(Sleeper.class),
            self,
            mock(KailashMetrics.class),
            new SlotTimeoutProperties(),
            org.mockito.Mockito.mock(ProviderSnapshotGuard.class));
    realSelf.set(realFacade);

    assertThatThrownBy(() -> realFacade.acquire(new AcquireRequest(null))).isSameAs(expected);
    verify(validatingService).validateAcquireRequest(any(), any());
    verify(validatingService, never()).shellSpecOf(any());
    verify(instanceService, never()).rankPoolCandidates(any(), any(), any(), any());
  }

  @Test
  void acquire_failFastDelegatesAcquireOnce() {

    Slot expected = mock(Slot.class);
    SlotEntity claimed = mock(SlotEntity.class);
    when(claimed.getSlotId()).thenReturn("slot-1");
    when(selfFacade.acquireClaimInTransaction(any(), anyString(), any(), any(), anyLong()))
        .thenReturn(claimed);
    when(selfFacade.acquireFinalizeInTransaction(
            eq("slot-1"), any(), eq(false), isNull(), anyLong(), any()))
        .thenReturn(expected);

    Slot got =
        facade.acquire(new AcquireRequest(new EngineTestSlotSpec("res", null), WhenFull.FAIL_FAST));

    assertThat(got).isSameAs(expected);
  }

  @Test
  void acquireWait_timesOutWithNoCapacity() {

    when(selfFacade.acquireClaimInTransaction(any(), anyString(), any(), any(), anyLong()))
        .thenThrow(noCapacity());

    assertThatThrownBy(
            () ->
                facade.acquire(
                    new AcquireRequest(new EngineTestSlotSpec("res", null), WhenFull.WAIT)))
        .isInstanceOf(ServiceUnavailableException.class)
        .hasMessageContaining("wait timeout");
  }

  @Test
  void acquireWait_nonCapacity503PropagatesImmediately() {
    when(selfFacade.acquireClaimInTransaction(any(), anyString(), any(), any(), anyLong()))
        .thenThrow(new ServiceUnavailableException(SlotErrorCode.NO_AVAILABLE_INSTANCE, "none"));

    assertThatThrownBy(
            () ->
                facade.acquire(
                    new AcquireRequest(new EngineTestSlotSpec("res", null), WhenFull.WAIT)))
        .isInstanceOf(ServiceUnavailableException.class)
        .hasMessageContaining("none");
  }

  @Test
  void acquireWait_interruptedGivesUpWithLastNoCapacity() throws Exception {
    when(selfFacade.acquireClaimInTransaction(any(), anyString(), any(), any(), anyLong()))
        .thenThrow(noCapacity());
    doThrow(new InterruptedException()).when(sleeper).sleep(any(Duration.class));

    assertThatThrownBy(
            () ->
                facade.acquire(
                    new AcquireRequest(new EngineTestSlotSpec("res", null), WhenFull.WAIT)))
        .isInstanceOf(ServiceUnavailableException.class)
        .hasMessageContaining("capacity full");
    assertThat(Thread.currentThread().isInterrupted()).isTrue();
    Thread.interrupted();

    ArgumentCaptor<Duration> slept = ArgumentCaptor.forClass(Duration.class);
    verify(sleeper).sleep(slept.capture());
    assertThat(slept.getValue()).isEqualTo(Duration.ofMillis(5));
  }
}
