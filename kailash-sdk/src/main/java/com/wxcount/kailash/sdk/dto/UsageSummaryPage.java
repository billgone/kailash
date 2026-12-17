/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import java.util.List;

/**
 * GET /api/usage/summary paging response ({@code { items, page, size, total }} shape — aligned with
 * the {@code AuditEventPage} SDK paging convention; row structure in {@link UsageSummaryView}).
 *
 * @param items per-user usage summary rows of the current page (a USER call always gets 0 or 1 row
 *     — only self; ROOT pages through everything)
 * @param page page number (0-based, echoes the request value)
 * @param size page size (echoes the request value)
 * @param total row-set size (size of the three-source owner union — after filtering)
 * @author kailash-sdk
 * @since 1.0
 */
public record UsageSummaryPage(List<UsageSummaryView> items, int page, int size, long total) {}
