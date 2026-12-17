/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.relay;

import tools.jackson.databind.JsonNode;

/**
 * Thin wrapper over a CDP frame — {@code raw} is the original JSON frame (a Jackson {@link
 * JsonNode}); the read accessors never rewrite it.
 *
 * <p>The frame input to the rewrite engine of
 * kailash/docs/superpowers/specs/2026-09-05-kailash-chrome-cdp-design.md §5.2: command frames
 * (client→chrome, carrying {@code id}) and event frames (chrome→client, no {@code id}). Field
 * extraction all goes through {@link JsonNode#path} for fault tolerance — a missing field returns
 * {@code MissingNode} instead of throwing, and scalars are read with defaults ({@code
 * method}/{@code sessionId} are {@code null} when missing).
 *
 * @author kailash-sdk
 * @since 1.0
 */
public record CdpFrame(JsonNode raw) {

  /**
   * Command-frame determination: a frame carrying {@code id} is a command (a client→chrome call).
   * The upstream (chrome→client) direction reuses the same test to split "response vs event": with
   * an id it is a command response (the {@code id} matches an in-flight command), without an id it
   * is an event push (see {@code com.wxcount.kailash.cdprelay.core.RewritePipeline#handleUpstream})
   * — it does not mean "upstream frames never carry an id".
   */
  public boolean isCommand() {
    return raw.has("id");
  }

  /**
   * The command id ({@code raw.path("id").asLong()}); 0 for event frames without an {@code id} —
   * this value must not be read in that case.
   */
  public long id() {
    return raw.path("id").asLong();
  }

  /** The method name (e.g. {@code Target.createTarget}); {@code null} when missing. */
  public String method() {
    return raw.path("method").asString(null);
  }

  /**
   * The params node; {@code MissingNode} when missing (not {@code null} — callers check with {@code
   * isMissingNode()}).
   */
  public JsonNode params() {
    return raw.path("params");
  }

  /**
   * The session id (the session that commands/events belong to in flat mode); {@code null} when
   * missing.
   */
  public String sessionId() {
    return raw.path("sessionId").asString(null);
  }

  /** Event-frame determination = not a command frame (a chrome→client event push). */
  public boolean isEvent() {
    return !isCommand();
  }
}
