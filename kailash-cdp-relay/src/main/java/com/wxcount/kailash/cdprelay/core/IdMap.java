/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.core;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicLong;

final class IdMap {

  static final long OWN_ID_BASE = 1L << 30;

  private final ConcurrentMap<Long, PendingCommand> downstreamByUpstream =
      new ConcurrentHashMap<>();
  private final ConcurrentMap<Long, Long> upstreamByDownstream = new ConcurrentHashMap<>();
  private final Set<Long> ownIds = ConcurrentHashMap.newKeySet();
  private final AtomicLong commandCounter = new AtomicLong();
  private final AtomicLong ownCounter = new AtomicLong();

  long registerCommand(long downstreamId, String method) {
    long upstreamId = commandCounter.incrementAndGet();
    if (upstreamId >= OWN_ID_BASE) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE, "upstream command id segment exhausted");
    }
    Long previous = upstreamByDownstream.put(downstreamId, upstreamId);
    if (previous != null) {
      downstreamByUpstream.remove(previous);
    }
    downstreamByUpstream.put(upstreamId, new PendingCommand(downstreamId, method));
    return upstreamId;
  }

  long registerOwn() {
    long ownId = OWN_ID_BASE + ownCounter.getAndIncrement();
    ownIds.add(ownId);
    return ownId;
  }

  PendingCommand takeCommand(long upstreamId) {
    PendingCommand pending = downstreamByUpstream.remove(upstreamId);
    if (pending != null) {

      upstreamByDownstream.remove(pending.downstreamId(), upstreamId);
    }
    return pending;
  }

  boolean takeOwn(long ownId) {
    return ownIds.remove(ownId);
  }

  record PendingCommand(long downstreamId, String method) {}
}
