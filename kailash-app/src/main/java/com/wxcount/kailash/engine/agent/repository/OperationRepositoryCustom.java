/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.repository;

import com.wxcount.kailash.engine.agent.repository.OperationEntity.OperationStatus;
import java.time.Instant;
import java.util.Collection;

interface OperationRepositoryCustom {

  int updateStatus(
      String id, Collection<OperationStatus> expected, OperationStatus next, Instant finishedAt);

  int complete(
      String id,
      Collection<OperationStatus> expected,
      OperationStatus status,
      String result,
      Instant finishedAt);

  int recordCancelledResult(String id, String result);
}
