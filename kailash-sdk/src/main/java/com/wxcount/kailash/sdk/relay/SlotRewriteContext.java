/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.relay;

import java.util.Set;

/**
 * Per-connection (downstream) rewrite context — maintained by the relay engine, read-only for
 * hooks.
 *
 * <p>Allow data sources per kailash/docs/superpowers/specs/2026-09-05-kailash-chrome-cdp-design.md
 * §5.2/§5.3: layer 1 parameter sanitization takes {@link #contextId()} as the allow value; layer 2
 * Target-domain commands are validated against {@link #allowedTargetIds()}; page-level events are
 * refused via the {@link #allowedSessionIds()} fallback.
 *
 * @author kailash-sdk
 * @since 1.0
 */
public interface SlotRewriteContext {

  /** The slot id this connection belongs to. */
  String slotId();

  /**
   * The slot's contextId = resourceName (browserContextId in the chrome case) — the allow value for
   * parameter sanitization.
   */
  String contextId();

  /**
   * The set of targets allowed for this slot (read-only view; the engine maintains it incrementally
   * from the event stream).
   */
  Set<String> allowedTargetIds();

  /**
   * The set of sessionIds allowed for this connection (read-only view; the engine maintains it from
   * filtered attachedToTarget events).
   */
  Set<String> allowedSessionIds();
}
