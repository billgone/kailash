/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import com.wxcount.kailash.sdk.validation.NotWeakPassword;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * ROOT password reset request for any user ({@code PATCH /api/users/{id}/password}): carries only
 * the new password — ROOT password changes skip old-password verification (the forgot-password
 * unlock path, kailash/docs/superpowers/specs/2026-09-02-kailash-simple-auth-design.md §0 decision
 * #7).
 *
 * <p>Validation: {@code @NotBlank} rejects empty strings/null (400), {@code @Size(min = 8)} rejects
 * short passwords and {@code @NotWeakPassword} rejects top-100 weak passwords
 * (docs/superpowers/plans/2026-09-11-oss-release-overview.md D14) — intercepted at the bean
 * validation layer, failures map to 400 {@code wxcount.validation.failed}.
 *
 * @param newPassword new plaintext password (at least 8 characters and not a weak password)
 * @author kailash-sdk
 * @since 1.0
 */
public record ChangePasswordRequest(@NotBlank @Size(min = 8) @NotWeakPassword String newPassword) {

  @Override
  public String toString() {
    return "ChangePasswordRequest[newPassword=" + (newPassword == null ? null : "***") + "]";
  }
}
