/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import com.wxcount.kailash.engine.pool.model.PgPoolResourceState;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PgPoolResourceStateTest {

  @Test
  void allowsExactlyTheDocumentedTransitions() {
    Map<PgPoolResourceState, Set<PgPoolResourceState>> allowed =
        new EnumMap<>(PgPoolResourceState.class);
    allowed.put(
        PgPoolResourceState.PREPARING,
        EnumSet.of(
            PgPoolResourceState.READY,
            PgPoolResourceState.IN_USE,
            PgPoolResourceState.REVOKING,
            PgPoolResourceState.RECYCLING,
            PgPoolResourceState.DISCARDING));
    allowed.put(
        PgPoolResourceState.READY,
        EnumSet.of(
            PgPoolResourceState.IN_USE,
            PgPoolResourceState.PREPARING,
            PgPoolResourceState.REVOKING,
            PgPoolResourceState.RECYCLING,
            PgPoolResourceState.DISCARDING));
    allowed.put(
        PgPoolResourceState.IN_USE,
        EnumSet.of(PgPoolResourceState.REVOKING, PgPoolResourceState.DISCARDING));
    allowed.put(
        PgPoolResourceState.REVOKING,
        EnumSet.of(
            PgPoolResourceState.RECYCLING,
            PgPoolResourceState.DISABLED,
            PgPoolResourceState.DISCARDING));
    allowed.put(
        PgPoolResourceState.RECYCLING,
        EnumSet.of(
            PgPoolResourceState.READY,
            PgPoolResourceState.DISABLED,
            PgPoolResourceState.DISCARDING));
    allowed.put(
        PgPoolResourceState.DISABLED,
        EnumSet.of(PgPoolResourceState.RECYCLING, PgPoolResourceState.DISCARDING));
    allowed.put(PgPoolResourceState.DISCARDING, EnumSet.noneOf(PgPoolResourceState.class));

    for (PgPoolResourceState from : PgPoolResourceState.values()) {
      for (PgPoolResourceState to : PgPoolResourceState.values()) {
        assertThat(from.canTransitionTo(to))
            .as("%s → %s", from, to)
            .isEqualTo(allowed.get(from).contains(to));
      }
    }
  }

  @Test
  void rejectsNullTarget() {
    for (PgPoolResourceState state : PgPoolResourceState.values()) {
      assertThat(state.canTransitionTo(null)).as("%s → null", state).isFalse();
    }
  }
}
