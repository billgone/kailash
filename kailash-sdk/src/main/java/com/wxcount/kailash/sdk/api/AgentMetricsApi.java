/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.api;

import com.wxcount.kailash.sdk.dto.AgentMetricsRefreshResponse;

/**
 * Manual agent-metrics refresh contract ({@code POST /api/agent-metrics/refresh}; agent metrics
 * forwarding design §9) — tells every connected remote agent to hand over a fresh metrics snapshot
 * right now, instead of waiting for the engine's scheduled pull.
 *
 * <p><b>ROOT-only</b>: any other role gets 403 (the gate lives in the server facade); anonymous
 * gets 401. The call is synchronous: per-agent pulls run in parallel and the response returns after
 * every target has a result (worst case about two pull timeouts). Partial failures do not change
 * the HTTP status — they are reported per agent in {@link AgentMetricsRefreshResponse}.
 */
public interface AgentMetricsApi {

  /**
   * Pulls a fresh metrics snapshot from the targeted agent(s) ({@code POST
   * /api/agent-metrics/refresh}; method name matches the operationId {@code refresh}).
   *
   * <p>Targeting: {@code agentId == null} refreshes all currently connected remote agents (the
   * embedded agent is never targeted — it has no WS connection); a non-blank {@code agentId}
   * narrows the refresh to that one agent. The same pull path as the scheduled pull runs (snapshot
   * validation, forwarding-state update, status metrics), so a manual refresh does not reset the
   * schedule.
   *
   * @param agentId the agent account name to refresh (optional query parameter; {@code null} = all
   *     connected remote agents; present but blank → 400)
   * @return one row per targeted agent (sorted by {@code agentId}) plus the three counts
   * @throws com.wxcount.common.exception.ForbiddenException the caller is not ROOT (FORBIDDEN, 403)
   * @throws com.wxcount.common.exception.BadRequestException {@code agentId} is present but blank
   *     (INVALID_ARGUMENT, 400 {@code kailash.invalid_argument})
   */
  AgentMetricsRefreshResponse refresh(String agentId);
}
