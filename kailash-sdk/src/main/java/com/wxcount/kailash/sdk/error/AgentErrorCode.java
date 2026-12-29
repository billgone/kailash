/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.error;

import com.wxcount.common.error.ErrorCodeRegistry;
import com.wxcount.common.error.StandardErrorCode;

/**
 * Data plane agent instruction error codes (prefix AGENT, number range 1xxx).
 *
 * <p>The enum static block self-registers into {@link ErrorCodeRegistry}; the English and Chinese
 * message texts ship in the same artifact as {@code i18n/kailash-messages}.
 */
public enum AgentErrorCode implements StandardErrorCode {

  /**
   * The control plane waited for the agent's execution result longer than the operation's validity
   * window allows (503 Service Unavailable).
   */
  AGENT_OPERATION_TIMEOUT("AGENT", 1001, "kailash.agent.operation_timeout", 503),

  /**
   * The instruction's current state does not allow reporting a result, e.g. reporting directly
   * without being claimed first (409 Conflict).
   */
  AGENT_OPERATION_CONFLICT("AGENT", 1002, "kailash.agent.operation_conflict", 409),

  /**
   * The agent is offline (WebSocket not connected); fail-fast — no buffering, no waiting (503
   * Service Unavailable).
   */
  DISCONNECTED("AGENT", 1003, "kailash.agent.disconnected", 503),

  /**
   * A control-plane-to-agent message exceeds the single-message limit (422 Unprocessable Entity).
   * The request was rejected before it was written to the WebSocket, so the agent connection stays
   * online and other requests are unaffected. The message includes the actual byte count and limit.
   *
   * <p>How {@code args[0]} (the reported byte count) is produced differs by operation: for
   * provision it is the real encoded instruction size; for acquire it is normally an upper-bound
   * estimate — the acquire-time recheck simulates the worst-case shell (max-length
   * resource/tenant/instance fields plus the future deprovision message), so the reported number is
   * deliberately at or above what the actual wire message would be. If the seed alone exceeds the
   * limit, the early rejection reports the seed's exact serialized size instead, which is a lower
   * bound on the complete message. The limit in {@code args[1]} and the operation type name in
   * {@code args[2]} are exact either way.
   */
  AGENT_MESSAGE_TOO_LARGE("AGENT", 1004, "kailash.agent.message_too_large", 422),

  /**
   * The agent produced a response larger than the single-message limit (502 Bad Gateway). The
   * instruction was already delivered and may have executed; only the response was replaced by a
   * compact error. Check the slot/resource state before retrying.
   */
  AGENT_RESPONSE_TOO_LARGE("AGENT", 1005, "kailash.agent.response_too_large", 502),

  /**
   * The agent version is newer than the control plane version; the control plane rejects it (409
   * Conflict). Upgrade the control plane to at least the agent's version, then restart the agent.
   */
  AGENT_VERSION_INCOMPATIBLE("AGENT", 1006, "kailash.agent.version_incompatible", 409);

  private final String modulePrefix;
  private final int sequence;
  private final String messageKey;
  private final int httpStatus;

  AgentErrorCode(String modulePrefix, int sequence, String messageKey, int httpStatus) {
    this.modulePrefix = modulePrefix;
    this.sequence = sequence;
    this.messageKey = messageKey;
    this.httpStatus = httpStatus;
  }

  @Override
  public String modulePrefix() {
    return modulePrefix;
  }

  @Override
  public int sequence() {
    return sequence;
  }

  @Override
  public String messageKey() {
    return messageKey;
  }

  @Override
  public int httpStatus() {
    return httpStatus;
  }

  static {
    for (AgentErrorCode code : values()) {
      ErrorCodeRegistry.register(code);
    }
  }
}
