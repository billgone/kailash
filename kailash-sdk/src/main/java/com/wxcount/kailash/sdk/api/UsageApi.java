/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.api;

import com.wxcount.kailash.sdk.dto.UsageSummaryPage;
import java.time.Instant;

/**
 * Per-user usage summary contract ({@code GET /api/usage/summary}; slot usage data design
 * kailash/docs/superpowers/specs/2026-11-23-kailash-slot-usage-data-design.md §3.4) — one endpoint,
 * two views, routed by role: USER is forcibly narrowed to their own single row (self-check); ROOT
 * pages through all users by owner_user_id.
 *
 * <p><b>Why a new endpoint instead of opening up {@code /api/audit/stats}</b>: audit stats is
 * ROOT-only (an audit-domain security boundary); opening it up for ordinary users' self-check would
 * expose the whole platform's event aggregation surface to USER. The summary endpoint is its own
 * domain, and USER narrowing is enforced server-side (the {@code owner} parameter passed by a USER
 * is neutralized — always their own userId).
 *
 * <p><b>Signature = openapi-generator output shape</b> (aligned with the {@link AuditApi} class
 * javadoc's tri-party implementation contract): method name = operationId ({@code usageSummary});
 * the server facade and the controller each implement the same signature, and the generated client
 * unconditionally {@code @Override}s this interface; paging parameters are primitive {@code int}
 * ({@code integer+int32=int} global mapping, same precedent as {@code ProbeApi.logs}).
 *
 * @author kailash-sdk
 * @since 1.0
 */
public interface UsageApi {

  /**
   * usageSummary: per-user usage summary ({@code GET /api/usage/summary}; method name matches the
   * operationId).
   *
   * <p><b>Row set</b> = the union of owner_user_id across the audit / snapshot / hourly three
   * sources (ROOT; USER always gets their own single row) — the user directory only supplies
   * display names; users missing from the directory (deleted) still produce rows (username=null),
   * never silently dropped.
   *
   * <p><b>Time window semantics</b>: {@code from}/{@code to} only apply to the six-metric
   * aggregation window (audit occurredAt, closed interval); the snapshot totals are current stock
   * and latestHour takes the newest rollup row — both unaffected by the window (detailed in the row
   * structure javadoc).
   *
   * @param from six-metric window lower bound (ISO-8601, inclusive; null = no lower bound)
   * @param to six-metric window upper bound (ISO-8601, inclusive; null = no upper bound; from &gt;
   *     to → 400)
   * @param page page number (0-based, default already resolved at the entry point; ignored for USER
   *     — always their own single row)
   * @param size page size (1-100, default 20 already resolved at the entry point; ignored for USER)
   * @param owner exact filter by holder userId (<b>effective for ROOT only</b> — web summary page
   *     search box; any value passed by a USER is neutralized, always self)
   * @return paginated per-user usage summary rows (ownerUserId ascending — stable paging)
   */
  UsageSummaryPage usageSummary(Instant from, Instant to, int page, int size, String owner);
}
