/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.relay;

import java.util.Objects;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Command rewrite decision (immutable, constructed via factory methods) — the return value of
 * {@link CdpRelayHooks#rewriteCommand}; the relay engine disposes of client→chrome command frames
 * according to {@link Action}
 * (kailash/docs/superpowers/specs/2026-09-05-kailash-chrome-cdp-design.md §5.2 layer 2,
 * command-level disposition).
 *
 * <p>Defensive contract: {@link #passWithRewrite(JsonNode)} deep-copies the incoming params — once
 * the decision is constructed, further mutations by the caller to the original node do not affect
 * the settled decision (decisions are immutable).
 *
 * @author kailash-sdk
 * @since 1.0
 */
public record CommandDecision(
    Action action, JsonNode rewrittenParams, ObjectNode synthesizedResult, String errorMessage) {

  /** The disposition action for a command. */
  public enum Action {
    /** Forward upstream as-is. */
    PASS_THROUGH,
    /** Forward upstream with params replaced by {@code rewrittenParams}. */
    PASS_WITH_REWRITE,
    /**
     * Do not forward upstream; deliver {@code synthesizedResult} to the client (after the relay
     * fills in the id).
     */
    SYNTHESIZE,
    /**
     * Reject: synthesize a chrome-style error response from {@code errorMessage} and deliver it to
     * the client; nothing is forwarded.
     */
    REJECT
  }

  /** Pass through: forward upstream as-is. */
  public static CommandDecision passThrough() {
    return new CommandDecision(Action.PASS_THROUGH, null, null, null);
  }

  /** Forward with rewrite: params are deep-copied and forwarded upstream as the new params. */
  public static CommandDecision passWithRewrite(JsonNode params) {
    Objects.requireNonNull(params, "passWithRewrite must carry new params");
    return new CommandDecision(Action.PASS_WITH_REWRITE, params.deepCopy(), null, null);
  }

  /**
   * Synthesize a response: nothing is forwarded upstream; the relay fills in the id and delivers
   * the result to the client.
   */
  public static CommandDecision synthesize(ObjectNode result) {
    Objects.requireNonNull(result, "synthesize must carry a synthesized result");
    return new CommandDecision(Action.SYNTHESIZE, null, result, null);
  }

  /**
   * Reject: nothing is forwarded upstream; the relay synthesizes a chrome-style error response from
   * the message and delivers it to the client.
   */
  public static CommandDecision reject(String message) {
    Objects.requireNonNull(message, "reject must carry an error message");
    return new CommandDecision(Action.REJECT, null, null, message);
  }
}
