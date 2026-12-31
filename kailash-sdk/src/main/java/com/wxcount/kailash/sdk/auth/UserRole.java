/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.auth;

/**
 * User roles (kailash/docs/superpowers/specs/2026-09-02-kailash-simple-auth-design.md §2, three
 * levels; AGENT was added in phase two of the control-plane/data-plane separation,
 * kailash/docs/superpowers/specs/2026-10-15-kailash-data-plane-separation-design.md): ROOT manages
 * category hot-switching and the user four operations; USER may only perform day-to-day slot
 * operations; AGENT is a data-plane service account — restricted to dataplane internal endpoints
 * and read-only queries (authorize/alive, and the phase-three agent instruction queue), never the
 * public slot REST surface.
 *
 * <p><b>Why in the sdk rather than the engine</b> (decided by the user 2026-09-02): the sdk's own
 * contract surface references the role enum at compile time (e.g. {@code UserApi} method signatures
 * take a {@code UserRole}), while the sdk cannot depend on the engine (dependency direction sdk ←
 * engine) — roles are an "authorization contract shared by the sdk api layer and the engine", so
 * they live in the sdk (the sdk already hosts {@code CredentialGroupMembership} and other runtime
 * common pieces as precedent). Historically plugin-driver main code also consumed it (the ROOT
 * check of the hatchet admin REST endpoint); that consumer was removed together with the hatchet
 * admin endpoint (2026-11-25).
 *
 * <p><b>AGENT generation in external mode</b>: tokens map to AGENT when their roles contain a
 * dedicated code from {@code kailash.auth.external.agent-roles} (default {@code KAILASH_AGENT} — a
 * placeholder wxcount-iam never issues), or their exact {@code sub} is listed in {@code
 * kailash.auth.external.agent-users}. Precedence is root-roles &gt; either AGENT channel &gt; USER,
 * with the same mapping on the directory side. Mapping codes are the permission codes the IAM
 * writes into the roles claim; shared user permissions must not be configured in {@code
 * agent-roles}.
 *
 * @author kailash-sdk
 * @since 1.0
 */
public enum UserRole {
  /**
   * Super administrator (a seeded singleton; category hot-switching + the user four operations +
   * any slot operation + dataplane endpoints).
   */
  ROOT,
  /** Regular user (day-to-day operations on its own slots only). */
  USER,
  /**
   * Data-plane service account (added in phase two of the control-plane/data-plane separation):
   * from phase three, external mode generates it via dedicated {@code
   * kailash.auth.external.agent-roles} or exact-subject {@code kailash.auth.external.agent-users}
   * matching: restricted to dataplane internal endpoints ({@code /api/internal/dataplane/*}) and
   * read-only queries; in local mode it is created by deployment-side root, and in external mode it
   * is generated from iam-issued service tokens via mapping (see the class javadoc).
   */
  AGENT
}
