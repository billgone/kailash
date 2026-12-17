/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import com.wxcount.kailash.sdk.validation.NotWeakPassword;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * self-service password change request ({@code PATCH /api/users/me/password}): old password + new
 * password — changing one's own password must verify the old one (old password mismatch → {@code
 * INVALID_OLD_PASSWORD}, kailash/docs/superpowers/specs/2026-09-02-kailash-simple-auth-design.md §0
 * decision #7).
 *
 * <p>Validation: {@code @NotBlank} on both fields rejects empty strings/null (400); the new
 * password length {@code @Size(min = 8)} rejects short passwords and {@code @NotWeakPassword}
 * rejects top-100 weak passwords (docs/superpowers/plans/2026-09-11-oss-release-overview.md D14) —
 * failures map to 400 {@code wxcount.validation.failed}; correctness of the old password is checked
 * in the service layer.
 *
 * @param oldPassword old plaintext password (for verification)
 * @param newPassword new plaintext password (at least 8 characters and not a weak password)
 * @author kailash-sdk
 * @since 1.0
 */
public record ChangeOwnPasswordRequest(
    @NotBlank String oldPassword, @NotBlank @Size(min = 8) @NotWeakPassword String newPassword) {

  @Override
  public String toString() {
    return "ChangeOwnPasswordRequest[oldPassword="
        + (oldPassword == null ? null : "***")
        + ", newPassword="
        + (newPassword == null ? null : "***")
        + "]";
  }
}
