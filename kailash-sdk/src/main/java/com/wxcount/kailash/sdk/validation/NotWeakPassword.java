/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * "Must not be a common weak password" constraint — a hit against {@link WeakPasswordBlacklist}
 * (the embedded top-100 list) is judged a violation.
 *
 * <p>Same layer as {@code @Size(min = 8)} (DTO bean validation; failure maps to a 400 {@code
 * wxcount.validation.failed}): length handles "too short", this constraint handles "long enough yet
 * ubiquitous". {@code null} passes (that is {@code @NotBlank}'s job).
 *
 * @author kailash-sdk
 * @since 1.0
 */
@Documented
@Constraint(validatedBy = NotWeakPasswordValidator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
public @interface NotWeakPassword {

  /**
   * The violation message (lands in the validation field-error map — states the criterion only,
   * never echoes the password itself).
   */
  String message() default "password is too common (top-100 weak-password blacklist)";

  /** Groups (unused — default group). */
  Class<?>[] groups() default {};

  /** Payload (unused). */
  Class<? extends Payload>[] payload() default {};
}
