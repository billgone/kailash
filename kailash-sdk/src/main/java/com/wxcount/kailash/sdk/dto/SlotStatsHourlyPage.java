/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import java.util.List;

/**
 * GET /api/slot-stats/hourly paging response ({@code { items, page, size, total }} shape — aligned
 * with the {@code UsageSummaryPage}/{@code AuditEventPage} SDK paging convention; row structure in
 * {@link SlotStatsHourly}).
 *
 * @param items group rows of the current page (default order hourBucket,desc; rows within a bucket
 *     tiebroken by id — paging neither repeats nor skips)
 * @param page page number (0-based, echoes the request value)
 * @param size page size (echoes the request value)
 * @param total number of group rows after filtering
 * @author kailash-sdk
 * @since 1.0
 */
public record SlotStatsHourlyPage(List<SlotStatsHourly> items, int page, int size, long total) {}
