/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.error.SlotErrorCode;

/**
 * slot connection credentials (a first-class contract field, carried per slot).
 *
 * <p>Contains exactly one group: {@code username+password} (the username/password group for
 * ES/PG/redis/mysql/ rabbitmq; minio's AK/SK fill the same two fields) or {@code token} (a hatchet
 * JWT). The values are slot-specific credentials — at acquire (creating the resource, issuing
 * credentials) the driver creates an independent user/key for each slot (e.g. redis per-slot ACL
 * users, pg/es/mysql per-slot roles and passwords, minio per-slot service accounts), authorized
 * only to access this slot's resources. Sharing one account across multiple acquires is a different
 * mechanism — the {@link com.wxcount.kailash.sdk.dto.SlotSpec#requestedCredentials()} credential
 * group (a request to join a shared group, with the effect defined by the driver); it does not
 * substitute for the per-slot carriage of this DTO, nor the other way around.
 *
 * <p><b>Redaction</b>: {@link #toString()} never prints plaintext (aligned with
 * HatchetChannelManager's "token never enters logs" discipline).
 *
 * @param username username (userPass group; always paired with password, otherwise null)
 * @param password password (userPass group; always paired with username, otherwise null)
 * @param token token (token group; a hatchet JWT, otherwise null)
 * @author kailash-sdk
 * @since 1.0
 */
public record SlotCredentials(String username, String password, String token) {

  public SlotCredentials {
    boolean hasUserPass = username != null && password != null;
    boolean hasToken = token != null;
    if (hasUserPass == hasToken) {
      throw new BadRequestException(
          SlotErrorCode.SPEC_FIELD_INVALID,
          "credentials must contain exactly one group: username+password or token");
    }
  }

  @Override
  public String toString() {
    return "SlotCredentials(username="
        + (username == null || username.isEmpty() ? null : "***")
        + ", password="
        + (password == null || password.isEmpty() ? null : "***")
        + ", token="
        + (token == null || token.isEmpty() ? null : "***")
        + ")";
  }
}
