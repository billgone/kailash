/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import java.util.List;

/**
 * Response of the manual agent-metrics refresh ({@code POST /api/agent-metrics/refresh}; agent
 * metrics forwarding design §9.3). The request always answers 200 even when some agents failed —
 * the top-level counts and the per-agent rows carry the outcome, so scripts and generated clients
 * only deal with one response shape.
 *
 * @param succeeded how many rows pulled successfully
 * @param failed how many rows failed (pull failure or agent not connected)
 * @param skipped how many rows were skipped (embedded agent has no pullable connection)
 * @param results one row per targeted agent, sorted by {@code agentId}
 * @author kailash-sdk
 * @since 1.0
 */
public record AgentMetricsRefreshResponse(
    int succeeded, int failed, int skipped, List<AgentMetricsRefreshResult> results) {}
