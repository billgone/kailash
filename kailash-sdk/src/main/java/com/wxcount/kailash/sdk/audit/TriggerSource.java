/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.audit;

/**
 * Audit event trigger sources (audit design
 * kailash/docs/superpowers/specs/2026-09-02-kailash-acquire-release-audit-design.md §4.3) — the
 * enum name is the {@code ka_audit_event.trigger_source} storage value.
 *
 * <p>The only path with two trigger sources is RELEASE: a manual API release records {@link #API}
 * (operator = the authenticated username), while a timeout reclamation records {@link #SWEEPER}
 * (operator = {@code system}). All other events currently have only the API source.
 *
 * @author kailash-sdk
 * @since 1.0
 */
public enum TriggerSource {
  /** Manual API call. */
  API,
  /** Automatic reclamation by the timeout sweeper ({@code SlotTimeoutSweeper}). */
  SWEEPER
}
