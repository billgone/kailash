/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redispinned.driver;

import com.wxcount.kailash.sdk.spi.SnapshotNotFoundException;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class InMemorySnapshotStore implements SnapshotStore {
  private final Map<String, byte[]> data = new ConcurrentHashMap<>();

  @Override
  public void save(String snapshotRef, byte[] payload) {
    data.put(snapshotRef, payload);
  }

  @Override
  public byte[] load(String snapshotRef) {
    byte[] payload = data.get(snapshotRef);
    if (payload == null) {
      throw new SnapshotNotFoundException(snapshotRef);
    }
    return payload;
  }

  @Override
  public void delete(String snapshotRef) {
    data.remove(snapshotRef);
  }

  @Override
  public long size(String snapshotRef) {
    byte[] payload = data.get(snapshotRef);
    if (payload == null) {
      throw new SnapshotNotFoundException(snapshotRef);
    }
    return payload.length;
  }
}
