/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

/**
 * Validator for {@link NotWeakPassword} — the decision logic lives entirely in {@link
 * WeakPasswordBlacklist#isWeak} (the constants and the criterion are cohesive in one file).
 *
 * <p>{@code null} passes (that is {@code @NotBlank}'s job — the bean validation convention: one
 * constraint, one criterion).
 *
 * @author kailash-sdk
 * @since 1.0
 */
public final class NotWeakPasswordValidator
    implements ConstraintValidator<NotWeakPassword, String> {

  @Override
  public boolean isValid(String value, ConstraintValidatorContext context) {
    return !WeakPasswordBlacklist.isWeak(value);
  }
}
