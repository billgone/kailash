/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.relay;

import java.util.Objects;
import tools.jackson.databind.JsonNode;

/**
 * Event rewrite decision (immutable, constructed via factory methods) — the return value of {@link
 * CdpRelayHooks#rewriteEvent}; the relay engine disposes of chrome→client event frames according to
 * {@link Action} (kailash/docs/superpowers/specs/2026-09-05-kailash-chrome-cdp-design.md §5.2 event
 * filtering: other-slot events are dropped, page-level events pass through).
 *
 * <p>Defensive contract: {@link #forwardWithRewrite(JsonNode)} follows the same contract as {@code
 * CommandDecision.passWithRewrite} — the incoming params are deep-copied, so further mutations by
 * the caller to the original node do not affect the settled decision.
 *
 * @author kailash-sdk
 * @since 1.0
 */
public record EventDecision(Action action, JsonNode rewrittenParams) {

  /** The disposition action for an event. */
  public enum Action {
    /** Forward downstream to the client as-is. */
    FORWARD,
    /** Forward downstream to the client with params replaced by {@code rewrittenParams}. */
    FORWARD_WITH_REWRITE,
    /** Drop: do not forward (other-slot event filtering). */
    DROP
  }

  /** Pass through: forward downstream to the client as-is. */
  public static EventDecision forward() {
    return new EventDecision(Action.FORWARD, null);
  }

  /**
   * Forward with rewrite: params are deep-copied and forwarded downstream to the client as the new
   * params.
   */
  public static EventDecision forwardWithRewrite(JsonNode params) {
    Objects.requireNonNull(params, "forwardWithRewrite must carry new params");
    return new EventDecision(Action.FORWARD_WITH_REWRITE, params.deepCopy());
  }

  /** Drop: do not forward downstream to the client. */
  public static EventDecision drop() {
    return new EventDecision(Action.DROP, null);
  }
}
