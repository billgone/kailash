/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.facade;

import com.wxcount.kailash.engine.audit.service.AuditService;
import com.wxcount.kailash.engine.pool.PoolMetrics;
import com.wxcount.kailash.engine.pool.PoolProperties;
import com.wxcount.kailash.engine.pool.service.PoolPrewarmService;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.service.SlotDriverResolver;
import com.wxcount.kailash.engine.slot.service.SlotService;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PoolFacadeLateResultTest {

  @Test
  void malformedResultIsRecordedAsInvalidLateAcquireResult() {
    PoolFacade facade = facade();
    doNothing().when(facade).onPrepareFailed(anyString(), anyLong(), anyString());

    facade.onLatePrepareResult("pool-1", 1, true, "not-json");

    verify(facade).onPrepareFailed("pool-1", 1, "invalid late ACQUIRE result");
  }

  @Test
  void malformedLateAcquireResultReopensMatchingDiscardTombstoneBeforeParsing() {
    PoolFacade facade = facade();
    doReturn(true).when(facade).reopenDiscardTombstoneForLateAcquire("pool-1", 1);

    facade.onLatePrepareResult("pool-1", 1, true, "not-json");

    verify(facade, never()).onAcquireResult(anyString(), anyLong(), anyString());
    verify(facade, never()).onPrepareFailed(anyString(), anyLong(), anyString());
  }

  @Test
  void infrastructureFailureKeepsOriginalExceptionClass() {
    PoolFacade facade = facade();
    doNothing().when(facade).onPrepareFailed(anyString(), anyLong(), anyString());
    doThrow(new DataAccessResourceFailureException("meta db unavailable"))
        .when(facade)
        .onAcquireResult(anyString(), anyLong(), anyString());

    facade.onLatePrepareResult("pool-1", 1, true, "{}");

    verify(facade)
        .onPrepareFailed("pool-1", 1, DataAccessResourceFailureException.class.getSimpleName());
  }

  private static PoolFacade facade() {
    AtomicReference<PoolFacade> self = new AtomicReference<>();
    PoolFacade facade =
        spy(
            new PoolFacade(
                mock(PoolPrewarmService.class),
                mock(InstanceService.class),
                mock(SlotDriverResolver.class),
                new PoolProperties(),
                JsonMapper.builder().build(),
                mock(AuditService.class),
                mock(PoolMetrics.class),
                () -> self.get()));
    self.set(facade);
    SlotService slotService = mock(SlotService.class);
    when(slotService.findColdStartPlaceholder(anyString())).thenReturn(Optional.empty());
    @SuppressWarnings("unchecked")
    ObjectProvider<SlotService> slotServices = mock(ObjectProvider.class);
    when(slotServices.getObject()).thenReturn(slotService);
    ReflectionTestUtils.setField(facade, "slotServices", slotServices);
    doReturn(false).when(facade).reopenDiscardTombstoneForLateAcquire(anyString(), anyLong());
    return facade;
  }
}
