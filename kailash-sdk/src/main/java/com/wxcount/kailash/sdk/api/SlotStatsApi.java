/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.api;

import com.wxcount.kailash.sdk.dto.SlotStatsHourlyPage;
import com.wxcount.kailash.sdk.dto.SlotStatsSamplePage;
import java.time.Instant;
import java.util.List;

/**
 * Slot usage query contract ({@code GET /api/slot-stats/samples} + {@code GET
 * /api/slot-stats/hourly}; slot usage data design
 * kailash/docs/superpowers/specs/2026-11-23-kailash-slot-usage-data-design.md §3.3/§3.5/§5) — raw
 * sample row queries + hourly pre-aggregated group row queries.
 *
 * <p><b>owner isolation</b>: USER calls are always narrowed to their own data (row owner = own
 * userId; the {@code owner} parameter passed in is neutralized); ROOT has no isolation and sees
 * everything, and can drill down precisely with the {@code owner} parameter (web summary/sample
 * pages drill down per user).
 *
 * <p><b>Signature = openapi-generator output shape</b> (aligned with the {@link AuditApi} class
 * javadoc's tri-party implementation contract): method name = operationId ({@code
 * listSamples}/{@code listHourly}); the server facade and the controller each implement the same
 * signature, and the generated client unconditionally {@code @Override}s this interface; paging
 * parameters are primitive {@code int} ({@code integer+int32=int} global mapping, same precedent as
 * {@code ProbeApi.logs}); paging responses use the SDK's own envelope ({@code {items, page, size,
 * total}}, same convention as {@code AuditEventPage}/{@code UsageSummaryPage} — the sdk has zero
 * Spring dependencies, no Spring {@code Page}).
 *
 * @author kailash-sdk
 * @since 1.0
 */
public interface SlotStatsApi {

  /**
   * listSamples: paginated query of raw sample rows ({@code GET /api/slot-stats/samples}; method
   * name matches the operationId).
   *
   * <p>Sample rows are 5-minute-level raw observations (retention defaults to 30 days); for hourly
   * trends use {@link #listHourly} (constant cost after rollup compression). For owner isolation
   * and attribution column semantics see the class javadoc and the {@link
   * com.wxcount.kailash.sdk.dto.SlotStatsSample} row structure javadoc (docCount=-1 /
   * sizeBytes="unknown" sentinels are treated as "unknown").
   *
   * @param slotId exact filter by slot (null = no filter; a USER specifying another user's slotId
   *     gets an empty page — owner isolation applies before this filter, preventing existence
   *     enumeration)
   * @param category filter by slot category (OR within the list; empty list/null = no filter)
   * @param from sampledAt window lower bound (ISO-8601, <b>inclusive</b>; null = no lower bound)
   * @param to sampledAt window upper bound (ISO-8601, <b>inclusive</b>; null = no upper bound; from
   *     &gt; to → 400)
   * @param page page number (0-based, default 0 already resolved at the entry point)
   * @param size page size (1-100, default 20 already resolved at the entry point; out-of-range is
   *     rejected with 400 rather than truncated)
   * @param sort sort spec (e.g. {@code "sampledAt,desc"}; null/default = {@code sampledAt,desc}; a
   *     field outside the whitelist or an illegal direction → 400; every sort appends a
   *     same-direction id tiebreaker so paging over same-instant rows neither repeats nor skips)
   * @param owner exact filter by holder userId (<b>effective for ROOT only</b> — web sample/summary
   *     page drill-down; any value passed by a USER is neutralized, always self)
   * @return paginated sample rows
   */
  SlotStatsSamplePage listSamples(
      String slotId,
      List<String> category,
      Instant from,
      Instant to,
      int page,
      int size,
      String sort,
      String owner);

  /**
   * listHourly: paginated query of hourly pre-aggregated group rows ({@code GET
   * /api/slot-stats/hourly}; method name matches the operationId).
   *
   * <p><b>Group-level rows</b> (aggregation key = hour × owner × tenant × agent × category — no
   * slotId parameter); a {@code null} metric column = the group has no valid sample (all probes
   * failed, not zero — see the {@link com.wxcount.kailash.sdk.dto.SlotStatsHourly} row structure
   * javadoc). Owner isolation is the same as {@link #listSamples}.
   *
   * @param category filter by slot category (OR within the list; empty list/null = no filter)
   * @param from hourBucket window lower bound (ISO-8601, <b>inclusive</b>; null = no lower bound)
   * @param to hourBucket window upper bound (ISO-8601, <b>inclusive</b>; null = no upper bound;
   *     from &gt; to → 400)
   * @param page page number (0-based, default 0 already resolved at the entry point)
   * @param size page size (1-100, default 20 already resolved at the entry point; out-of-range is
   *     rejected with 400 rather than truncated)
   * @param sort sort spec (e.g. {@code "hourBucket,desc"}; null/default = {@code hourBucket,desc};
   *     a field outside the whitelist or an illegal direction → 400; every sort appends a
   *     same-direction id tiebreaker)
   * @param owner exact filter by holder userId (<b>effective for ROOT only</b> — web summary page
   *     trend drill-down; any value passed by a USER is neutralized, always self)
   * @return paginated group rows
   */
  SlotStatsHourlyPage listHourly(
      List<String> category,
      Instant from,
      Instant to,
      int page,
      int size,
      String sort,
      String owner);
}
