/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.relay;

/**
 * The ServiceLoader registration carrier for CDP rewrite hooks (same pattern as the SpecModule
 * registration) — hook implementers (e.g. chrome-sdk) register their implementation class via
 * META-INF/services/com.wxcount.kailash.sdk.relay.CdpRelayHooksProvider; collectors (the engine or
 * a standalone cdp-relay host) gather them through the single source {@link CdpRelayHooksCatalog}.
 * The category must be carried explicitly: what the ServiceLoader hands up are bare instances with
 * no driver to attach to.
 *
 * @author kailash-sdk
 * @since 1.0
 */
public interface CdpRelayHooksProvider {

  /**
   * The name of the category these hooks belong to (e.g. "chrome").
   *
   * @return the category identifier, in the same namespace as SlotDriver#categoryId
   */
  String category();

  /**
   * The CDP rewrite hooks for this category.
   *
   * @return the hooks instance (a stateless implementation may return a shared singleton)
   */
  CdpRelayHooks hooks();
}
