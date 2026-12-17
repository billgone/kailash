/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto.audit;

import java.util.List;

/**
 * Audit event page response envelope (audit design
 * kailash/docs/superpowers/specs/2026-09-02-kailash-acquire-release-audit-design.md §5.1 response —
 * {@code { items, page, size, total }}).
 *
 * @param items the event list of the current page
 * @param page page number (0-based)
 * @param size page size
 * @param total number of entries matching the filter
 * @author kailash-sdk
 * @since 1.0
 */
public record AuditEventPage(List<AuditEventView> items, int page, int size, long total) {}
