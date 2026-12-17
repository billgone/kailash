/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.facade;

import com.wxcount.kailash.engine.slot.service.SlotListQuery;
import com.wxcount.kailash.engine.slot.service.SlotQueryService;
import com.wxcount.kailash.engine.slot.service.SnapshotListQuery;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.dto.SlotView;
import com.wxcount.kailash.sdk.dto.Snapshot;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class SlotQueryFacade implements SlotQueryApi {

  private final SlotQueryService slotQueryService;

  public SlotQueryFacade(SlotQueryService slotQueryService) {
    this.slotQueryService = slotQueryService;
  }

  @Override
  @Transactional(readOnly = true)
  public Page<SlotView> listSlots(SlotListQuery query) {
    return slotQueryService.pageSlots(query, AuthContext.get());
  }

  @Override
  @Transactional(readOnly = true)
  public Page<Snapshot> listSnapshots(SnapshotListQuery query) {
    return slotQueryService.pageSnapshots(query, AuthContext.get());
  }
}
