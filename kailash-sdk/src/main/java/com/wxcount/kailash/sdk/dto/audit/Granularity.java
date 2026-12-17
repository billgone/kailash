/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto.audit;

/**
 * Usage statistics time bucket granularity (audit design
 * kailash/docs/superpowers/specs/2026-09-02-kailash-acquire-release-audit-design.md §5.4 — the
 * legal values of {@code AuditApi.auditStats}'s granularity parameter; absent/null = whole-period
 * aggregate).
 *
 * @author kailash-sdk
 * @since 1.0
 */
public enum Granularity {
  /** Bucket by hour (bucket boundaries at UTC hours). */
  HOUR,
  /** Bucket by day (bucket boundaries at UTC days). */
  DAY
}
