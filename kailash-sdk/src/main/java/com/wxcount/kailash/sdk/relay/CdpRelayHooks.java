/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.relay;

/**
 * Rewrite policy SPI — implementations are provided by category driver jars; the relay engine
 * invokes it once per frame.
 *
 * <p>All rewrite judgment of the two-layer model in
 * kailash/docs/superpowers/specs/2026-09-05-kailash-chrome-cdp-design.md §5.2 (layer 1 generic
 * parameter sanitization + layer 2 explicit lists) is carried by the implementation; the engine
 * only executes the disposition returned as {@link CommandDecision}/{@link EventDecision} — the
 * relay has zero chrome knowledge. Implementations register via {@link CdpRelayHooksProvider}
 * (META-INF/services) and are collected by {@link CdpRelayHooksCatalog} through the ServiceLoader —
 * the engine takes the table from this single source at assembly time (the former {@code
 * SlotDriver#cdpRelayHooks()} SPI was removed).
 *
 * @author kailash-sdk
 * @since 1.0
 */
public interface CdpRelayHooks {

  /**
   * Callback when the downstream connection is established (after the handshake passes) —
   * implementations may initialize their own state; the default is a no-op.
   */

  @SuppressWarnings("PMD.UncommentedEmptyMethodBody")
  default void onConnect(SlotRewriteContext ctx) {}

  /**
   * Rewrite decision for a command frame (client→chrome) — invoked by the engine once per frame.
   *
   * @param frame the inbound command frame (thin read-only wrapper)
   * @param ctx the rewrite context of this connection (read-only)
   * @return the disposition decision (pass through / rewrite / synthesize / reject)
   */
  CommandDecision rewriteCommand(CdpFrame frame, SlotRewriteContext ctx);

  /**
   * Rewrite decision for an event frame (chrome→client) — invoked by the engine once per frame.
   *
   * @param frame the inbound event frame (thin read-only wrapper)
   * @param ctx the rewrite context of this connection (read-only)
   * @return the disposition decision (forward / forward with rewrite / drop)
   */
  EventDecision rewriteEvent(CdpFrame frame, SlotRewriteContext ctx);

  /**
   * Callback when the downstream connection closes — implementations may clean up their own state;
   * the default is a no-op.
   */

  @SuppressWarnings("PMD.UncommentedEmptyMethodBody")
  default void onClose(SlotRewriteContext ctx) {}
}
