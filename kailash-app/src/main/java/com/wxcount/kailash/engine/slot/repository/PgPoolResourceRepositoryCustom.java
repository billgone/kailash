/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import com.wxcount.kailash.engine.pool.model.PgPoolResourceState;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

interface PgPoolResourceRepositoryCustom {

  Optional<PgPoolResourceEntity> findByIdForUpdate(String id);

  List<PgPoolResourceEntity> lockRecyclableByInstanceNameForUpdate(String instanceName);

  Optional<PgPoolResourceEntity> lockOldestReadyByInstanceNameForUpdate(String instanceName);

  List<PgPoolResourceEntity> lockByInstanceAndStateForUpdate(
      String instanceName, PgPoolResourceState state);

  List<PgPoolResourceEntity> lockExpiredDiscardTombstonesForUpdate(Instant cutoff);
}
