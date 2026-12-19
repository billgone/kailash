/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

/**
 * One agent's row of the manual agent-metrics refresh result ({@code POST
 * /api/agent-metrics/refresh}; agent metrics forwarding design §9.3 — one row per targeted agent,
 * the list is sorted by {@code agentId}).
 *
 * @param agentId the targeted agent account name (AGENT username)
 * @param outcome the per-agent verdict — a fixed closed set: {@code success} (a pull was issued and
 *     completed), {@code failed} (the pull failed, or was never issued because the agent is not
 *     connected), or {@code skipped} (the target is the embedded agent — it shares the engine JVM
 *     and has no WS connection to pull)
 * @param elapsedMs wall time from dispatching the pull to having its result, in milliseconds;
 *     {@code 0} when no pull was issued (skipped / not connected)
 * @param familyCount the number of metric families in the accepted snapshot; only set on {@code
 *     success}, {@code null} otherwise
 * @param reason why the row is not a plain success — a fixed closed set: {@code timeout}, {@code
 *     disconnected}, {@code agent_error}, {@code invalid_snapshot}, {@code not_connected}, {@code
 *     embedded_agent}; {@code null} on {@code success}
 * @author kailash-sdk
 * @since 1.0
 */
public record AgentMetricsRefreshResult(
    String agentId, String outcome, long elapsedMs, Integer familyCount, String reason) {}
