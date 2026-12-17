/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.facade;

import com.wxcount.kailash.engine.slot.service.SlotListQuery;
import com.wxcount.kailash.engine.slot.service.SnapshotListQuery;
import com.wxcount.kailash.sdk.dto.SlotView;
import com.wxcount.kailash.sdk.dto.Snapshot;
import org.springframework.data.domain.Page;

public interface SlotQueryApi {

  Page<SlotView> listSlots(SlotListQuery query);

  Page<Snapshot> listSnapshots(SnapshotListQuery query);
}
