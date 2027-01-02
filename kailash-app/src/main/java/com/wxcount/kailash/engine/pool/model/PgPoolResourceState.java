/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.pool.model;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

public enum PgPoolResourceState {
  PREPARING,
  READY,
  IN_USE,
  REVOKING,
  RECYCLING,
  DISABLED,
  DISCARDING;

  private static final Map<PgPoolResourceState, Set<PgPoolResourceState>> ALLOWED =
      allowedTransitions();

  public boolean canTransitionTo(PgPoolResourceState next) {
    return next != null && ALLOWED.get(this).contains(next);
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private static Map<PgPoolResourceState, Set<PgPoolResourceState>> allowedTransitions() {
    Map<PgPoolResourceState, Set<PgPoolResourceState>> allowed =
        new EnumMap<>(PgPoolResourceState.class);
    allowed.put(PREPARING, EnumSet.of(READY, IN_USE, REVOKING, RECYCLING, DISCARDING));
    allowed.put(READY, EnumSet.of(IN_USE, PREPARING, REVOKING, RECYCLING, DISCARDING));
    allowed.put(IN_USE, EnumSet.of(REVOKING, DISCARDING));
    allowed.put(REVOKING, EnumSet.of(RECYCLING, DISABLED, DISCARDING));
    allowed.put(RECYCLING, EnumSet.of(READY, DISABLED, DISCARDING));
    allowed.put(DISABLED, EnumSet.of(RECYCLING, DISCARDING));
    allowed.put(DISCARDING, EnumSet.noneOf(PgPoolResourceState.class));
    return allowed;
  }
}
