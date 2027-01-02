/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agentcore.kernel;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wxcount.common.exception.BadRequestException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PoolSequenceTrackerTest {

  @Test
  void discardMovesActiveSequenceToTombstoneAndRejectsLateAcquire() {
    PoolSequenceTracker tracker = new PoolSequenceTracker();
    tracker.accept("pool-1", 4L, 2L);

    tracker.discard("pool-1");

    assertThat(tracker.activeSize()).isZero();
    assertThat(tracker.tombstoneSize()).isEqualTo(1);
    assertThatThrownBy(() -> tracker.accept("pool-1", 4L, 3L))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("has been discarded");
  }

  @Test
  void discardTombstoneAllowsOnlySameOrNewerDiscardReplay() {
    PoolSequenceTracker tracker = new PoolSequenceTracker();
    tracker.accept("pool-1", 4L, 2L, "DISCARD");
    tracker.discard("pool-1");

    tracker.accept("pool-1", 4L, 2L, "DISCARD");
    tracker.accept("pool-1", 4L, 3L, "DISCARD");

    for (String operation : List.of("ACQUIRE", "RECYCLE", "REVOKE", "PROVISION")) {
      assertThatThrownBy(() -> tracker.accept("pool-1", 4L, 4L, operation))
          .isInstanceOf(BadRequestException.class)
          .hasMessageContaining("has been discarded");
    }
    assertThatThrownBy(() -> tracker.accept("pool-1", 4L, 2L, "DISCARD"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("stale pool attempt");
    assertThat(tracker.activeSize()).isZero();
    assertThat(tracker.tombstoneSize()).isEqualTo(1);
  }

  @Test
  void tombstonesAreBoundedAndMostRecentlyDiscardedResourcesStayProtected() {
    PoolSequenceTracker tracker = new PoolSequenceTracker(2);
    tracker.accept("pool-1", 1L, 1L);
    tracker.accept("pool-2", 1L, 1L);
    tracker.accept("pool-3", 1L, 1L);
    tracker.discard("pool-1");
    tracker.discard("pool-2");
    tracker.discard("pool-3");

    assertThat(tracker.activeSize()).isZero();
    assertThat(tracker.tombstoneSize()).isEqualTo(2);
    assertThatThrownBy(() -> tracker.accept("pool-2", 1L, 2L))
        .isInstanceOf(BadRequestException.class);
    assertThatThrownBy(() -> tracker.accept("pool-3", 1L, 2L))
        .isInstanceOf(BadRequestException.class);

    tracker.accept("pool-1", 1L, 2L);
    assertThat(tracker.activeSize()).isEqualTo(1);
  }

  @Test
  void tombstoneHitRefreshesLruOrder() {
    PoolSequenceTracker tracker = new PoolSequenceTracker(2);
    tracker.discard("pool-1");
    tracker.discard("pool-2");
    assertThatThrownBy(() -> tracker.accept("pool-1", 1L, 1L))
        .isInstanceOf(BadRequestException.class);

    tracker.discard("pool-3");

    assertThatThrownBy(() -> tracker.accept("pool-1", 1L, 1L))
        .isInstanceOf(BadRequestException.class);
    tracker.accept("pool-2", 1L, 1L);
    assertThat(tracker.activeSize()).isEqualTo(1);
  }

  @Test
  void firstTombstoneEvictionWarnsOnceWithCapacityAndCount() {
    PoolSequenceTracker tracker = new PoolSequenceTracker(1);
    Logger logger = (Logger) LoggerFactory.getLogger(PoolSequenceTracker.class);
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    logger.addAppender(appender);
    try {
      tracker.discard("pool-1");
      tracker.discard("pool-2");
      tracker.discard("pool-3");

      List<ILoggingEvent> warnings =
          appender.list.stream().filter(event -> event.getLevel() == Level.WARN).toList();
      assertThat(warnings).hasSize(1);
      assertThat(warnings.getFirst().getFormattedMessage())
          .contains("capacity=1", "evicted=1", "totalEvicted=1");
      assertThat(tracker.tombstoneSize()).isEqualTo(1);
    } finally {
      logger.detachAppender(appender);
      appender.stop();
    }
  }

  @Test
  void activeEntriesStayUntilDiscardAndReplayIsIdempotent() {
    PoolSequenceTracker tracker = new PoolSequenceTracker();
    tracker.accept("pool-active", 2L, 3L);
    tracker.accept("pool-active", 2L, 3L);

    assertThat(tracker.activeSize()).isEqualTo(1);
    assertThat(tracker.tombstoneSize()).isZero();
    assertThatThrownBy(() -> tracker.accept("pool-active", 1L, 4L))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("stale pool generation");
    assertThatThrownBy(() -> tracker.accept("pool-active", 2L, 2L))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("stale pool attempt");
  }
}
