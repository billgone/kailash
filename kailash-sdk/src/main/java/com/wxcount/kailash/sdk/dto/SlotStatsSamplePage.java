/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import java.util.List;

/**
 * GET /api/slot-stats/samples paging response ({@code { items, page, size, total }} shape — aligned
 * with the {@code UsageSummaryPage}/{@code AuditEventPage} SDK paging convention; row structure in
 * {@link SlotStatsSample}).
 *
 * @param items sample rows of the current page (default order sampledAt,desc; same-instant rows
 *     tiebroken by id — paging neither repeats nor skips)
 * @param page page number (0-based, echoes the request value)
 * @param size page size (echoes the request value)
 * @param total number of rows after filtering
 * @author kailash-sdk
 * @since 1.0
 */
public record SlotStatsSamplePage(List<SlotStatsSample> items, int page, int size, long total) {}
