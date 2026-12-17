/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.remote;

public final class RelayCredentials {

  private static final ThreadLocal<String> STORE = new ThreadLocal<>();

  private RelayCredentials() {}

  public static void set(String raw) {
    STORE.set(raw);
  }

  public static String get() {
    return STORE.get();
  }

  public static void clear() {
    STORE.remove();
  }
}
