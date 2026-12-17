/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot;

import com.wxcount.kailash.sdk.spi.SnapshotStore;
import java.util.NoSuchElementException;
import org.springframework.beans.factory.ObjectProvider;

public final class SnapshotStoreProviders {

  private SnapshotStoreProviders() {}

  public static ObjectProvider<SnapshotStore> empty() {
    return new ObjectProvider<>() {
      @Override
      public SnapshotStore getObject() {
        throw new NoSuchElementException("no snapshot store in a pure control-plane process");
      }
    };
  }

  public static ObjectProvider<SnapshotStore> of(SnapshotStore store) {
    return new ObjectProvider<>() {
      @Override
      public SnapshotStore getObject() {
        return store;
      }

      @Override
      public SnapshotStore getIfAvailable() {
        return store;
      }
    };
  }
}
