/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Self-service profile update request ({@code PATCH /api/users/me}, any authenticated user may
 * change only themselves): both username/nickname are <strong>optional</strong>, with at least one
 * field provided (kailash/docs/superpowers/specs/2026-09-02-kailash-simple-ui-design.md §2 decision
 * 13 — the profile dialog changes username/nickname; roles cannot be self-changed, hence they are
 * not in the field set).
 *
 * <p><b>Layered validation</b> (unlike {@link CreateUserRequest}'s required-field pattern): both
 * fields are optional and carry no {@code @NotBlank} (leaving {@code username} null keeps it
 * unchanged). When {@code username} is provided (non-null), bean validation enforces {@code
 * [A-Za-z0-9_.@-]{1,64}} (shared with {@link LoginRequest} and {@link CreateUserRequest}) at the
 * HTTP boundary; cross-field and uniqueness semantics live in the service: ① both fields
 * null/blank-only → 400 {@code kailash.invalid_argument}; ② values are trimmed before persistence;
 * ③ uniqueness conflicts yield 409 ({@code username_taken}/{@code nickname_taken}, the same error
 * codes as create).
 *
 * @param username the new username (optional; when non-null, 1–64 chars matching {@code
 *     [A-Za-z0-9_.@-]+}, globally unique)
 * @param nickName the new nickname (optional, globally unique)
 * @author kailash-sdk
 * @since 1.0
 */
public record UpdateOwnProfileRequest(
    @Size(max = LoginRequest.USERNAME_MAX_LENGTH, message = LoginRequest.USERNAME_MESSAGE)
        @Pattern(regexp = LoginRequest.USERNAME_PATTERN, message = LoginRequest.USERNAME_MESSAGE)
        String username,
    String nickName) {}
