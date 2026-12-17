/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.relay;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import java.util.HashMap;
import java.util.Map;
import java.util.ServiceLoader;

/**
 * The single-source collector of {@link CdpRelayHooksProvider} implementations — shared by the
 * engine and the standalone cdp-relay host, so the collection logic exists only here. A duplicate
 * registration for the same category is an assembly error and fails fast (same style as the
 * engine's startup reconciliation — no fallback, never silently take the first).
 *
 * @author kailash-sdk
 * @since 1.0
 */
public final class CdpRelayHooksCatalog {

  private CdpRelayHooksCatalog() {}

  /**
   * Collects all providers via the ServiceLoader and indexes them by category.
   *
   * @return an immutable category → hooks map (empty when there are no providers)
   */
  public static Map<String, CdpRelayHooks> loadByCategory() {
    return loadByCategory(ServiceLoader.load(CdpRelayHooksProvider.class));
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  static Map<String, CdpRelayHooks> loadByCategory(Iterable<CdpRelayHooksProvider> providers) {
    Map<String, CdpRelayHooks> byCategory = new HashMap<>();
    for (CdpRelayHooksProvider provider : providers) {
      CdpRelayHooks previous = byCategory.putIfAbsent(provider.category(), provider.hooks());
      if (previous != null) {
        throw new InternalErrorException(
            SystemErrorCode.CONFIGURATION_ERROR,
            "duplicate CdpRelayHooksProvider for category: " + provider.category());
      }
    }
    return Map.copyOf(byCategory);
  }
}
