/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.audit.service;

public final class ClientIpContext {

  private static final ThreadLocal<String> STORE = new ThreadLocal<>();

  private ClientIpContext() {}

  public static void set(String clientIp) {
    STORE.set(clientIp);
  }

  public static String get() {
    return STORE.get();
  }

  public static void clear() {
    STORE.remove();
  }
}
