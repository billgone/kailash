/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.core;

import com.wxcount.common.exception.InternalErrorException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IdMapTest {

  @Test
  @DisplayName(
      "command roundtrip: registerCommand returns upstream id, takeCommand restores"
          + " downstream id + method (one-shot)")
  void commandRoundtrip_onetime() {
    IdMap idMap = new IdMap();
    long upstreamId = idMap.registerCommand(42L, "Target.getTargets");
    assertThat(upstreamId).isBetween(1L, IdMap.OWN_ID_BASE - 1);

    assertThat(idMap.takeCommand(upstreamId))
        .isEqualTo(new IdMap.PendingCommand(42L, "Target.getTargets"));

    assertThat(idMap.takeCommand(upstreamId)).isNull();
  }

  @Test
  @DisplayName(
      "multiple commands: downstream ids get distinct upstream ids, lookups do not"
          + " cross-talk (method rides each roundtrip)")
  void multipleCommands_distinctUpstreamIds() {
    IdMap idMap = new IdMap();
    long u1 = idMap.registerCommand(100L, "Target.createTarget");
    long u2 = idMap.registerCommand(200L, "Target.getTargets");
    assertThat(u1).isNotEqualTo(u2);

    assertThat(idMap.takeCommand(u2))
        .isEqualTo(new IdMap.PendingCommand(200L, "Target.getTargets"));
    assertThat(idMap.takeCommand(u1))
        .isEqualTo(new IdMap.PendingCommand(100L, "Target.createTarget"));
  }

  @Test
  @DisplayName(
      "own segment isolation: registerOwn allocates from OWN_ID_BASE, command map ignores own ids")
  void ownSegment_separated() {
    IdMap idMap = new IdMap();
    long own1 = idMap.registerOwn();
    long own2 = idMap.registerOwn();
    assertThat(own1).isGreaterThanOrEqualTo(IdMap.OWN_ID_BASE);
    assertThat(own2).isGreaterThan(own1);

    assertThat(idMap.registerCommand(1L, "Page.enable")).isLessThan(IdMap.OWN_ID_BASE);

    assertThat(idMap.takeCommand(own1)).isNull();
  }

  @Test
  @DisplayName(
      "own lookup: takeOwn succeeds once then expires (one-shot), unregistered own ids"
          + " never match")
  void ownTake_onetimeAndMiss() {
    IdMap idMap = new IdMap();
    long ownId = idMap.registerOwn();
    assertThat(idMap.takeOwn(ownId)).isTrue();
    assertThat(idMap.takeOwn(ownId)).isFalse();

    assertThat(idMap.takeOwn(IdMap.OWN_ID_BASE + 999L)).isFalse();
  }

  @Test
  @DisplayName("miss: unknown upstream id lookup returns null (caller logs warn and drops)")
  void unknownUpstreamId_miss() {
    IdMap idMap = new IdMap();
    assertThat(idMap.takeCommand(999_999L)).isNull();
  }

  @Test
  @DisplayName(
      "duplicate downstream id: re-registration replaces the old mapping (old upstream id"
          + " invalidated, new upstream id restores the same downstream id + latest method)")
  void duplicateDownstreamId_replaced() {
    IdMap idMap = new IdMap();
    long u1 = idMap.registerCommand(7L, "Target.getTargets");
    long u2 = idMap.registerCommand(7L, "Target.closeTarget");
    assertThat(u2).isNotEqualTo(u1);

    assertThat(idMap.takeCommand(u1)).isNull();
    assertThat(idMap.takeCommand(u2)).isEqualTo(new IdMap.PendingCommand(7L, "Target.closeTarget"));
  }

  @Test
  @DisplayName(
      "concurrency safety: multi-threaded register+take roundtrips, each restores only its"
          + " own downstream id, own ids globally unique (no cross-talk, no exceptions)")
  void concurrentRegisterAndTake_noCrossTalk() throws Exception {
    IdMap idMap = new IdMap();
    int threads = 8;
    int rounds = 200;
    Set<Long> allOwnIds = ConcurrentHashMap.newKeySet();
    try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
      List<Future<Long>> futures = new ArrayList<>();
      for (int t = 0; t < threads; t++) {
        long downstreamId = 1_000L + t;
        futures.add(
            pool.submit(
                () -> {
                  long lastOwnId = -1L;
                  for (int i = 0; i < rounds; i++) {
                    long ownId = idMap.registerOwn();
                    assertThat(ownId).isGreaterThanOrEqualTo(IdMap.OWN_ID_BASE);
                    assertThat(allOwnIds.add(ownId))
                        .as("own id %s allocated twice", ownId)
                        .isTrue();
                    long upstreamId = idMap.registerCommand(downstreamId, "Page.enable");
                    assertThat(upstreamId).isBetween(1L, IdMap.OWN_ID_BASE - 1);
                    assertThat(idMap.takeCommand(upstreamId))
                        .isEqualTo(new IdMap.PendingCommand(downstreamId, "Page.enable"));
                    assertThat(idMap.takeOwn(ownId)).isTrue();
                    lastOwnId = ownId;
                  }
                  return lastOwnId;
                }));
      }
      for (Future<Long> future : futures) {
        assertThat(future.get(30, TimeUnit.SECONDS)).isGreaterThanOrEqualTo(IdMap.OWN_ID_BASE);
      }
    }
    assertThat(allOwnIds).hasSize(threads * rounds);
  }

  @Test
  void registerCommand_exhaustedSegmentFailsFast() throws Exception {
    IdMap idMap = new IdMap();
    java.lang.reflect.Field counter = IdMap.class.getDeclaredField("commandCounter");
    counter.setAccessible(true);
    ((java.util.concurrent.atomic.AtomicLong) counter.get(idMap)).set(IdMap.OWN_ID_BASE - 1);

    assertThatThrownBy(() -> idMap.registerCommand(1L, "Target.getTargets"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessage("upstream command id segment exhausted");
  }
}
