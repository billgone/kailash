/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.error;

import com.wxcount.common.error.ErrorCodeRegistry;
import com.wxcount.common.error.StandardErrorCode;

/**
 * Kailash generic error codes (prefix KAILASH, number range 4xxx).
 *
 * <p>The enum static block self-registers into {@link ErrorCodeRegistry}. The messageKey maps to an
 * i18n resource key and the message text is provided by the resource files (following the tangka
 * pattern — no Chinese message hardcoded inside the enum).
 */
public enum KailashErrorCode implements StandardErrorCode {

  /**
   * Invalid argument (400 Bad Request, e.g. a validation failure or an out-of-range enum value).
   */
  INVALID_ARGUMENT("KAILASH", 4001, "kailash.invalid_argument", 400),

  /** The tenant does not exist (404 Not Found). */
  TENANT_NOT_FOUND("KAILASH", 4002, "kailash.tenant.not_found", 404),

  /**
   * The tenant ID already exists (409 Conflict, POST /api/tenants colliding with a registered
   * primary key).
   */
  TENANT_ALREADY_EXISTS("KAILASH", 4005, "kailash.tenant.already_exists", 409),

  /**
   * Service unavailable (503 Service Unavailable, e.g. the external user directory is unreachable
   * or meta-pg is not configured).
   */
  SERVICE_UNAVAILABLE("KAILASH", 4003, "kailash.service_unavailable", 503),

  /** Internal error (500 Internal Server Error, e.g. an SQL execution failure). */
  INTERNAL_ERROR("KAILASH", 4004, "kailash.internal_error", 500),

  /**
   * Unprocessable entity (422, e.g. a request that is syntactically valid but semantically
   * rejected). Primarily the engine-side fallback code for remote 422 failures (W2-Major 3 status
   * table completion).
   */
  UNPROCESSABLE_ENTITY("KAILASH", 4006, "kailash.unprocessable_entity", 422),

  /**
   * Rate limited (429 Too Many Requests). Primarily the engine-side fallback code for remote 429
   * failures (W2-Major 3 status table completion).
   */
  RATE_LIMITED("KAILASH", 4007, "kailash.rate_limited", 429),

  /**
   * Bad gateway (502, e.g. an upstream/upstream-agent failure). Primarily the engine-side fallback
   * code for remote 502 failures (W2-Major 3 status table completion).
   */
  BAD_GATEWAY("KAILASH", 4008, "kailash.bad_gateway", 502),

  /**
   * Gateway timeout (504, e.g. an upstream/upstream-agent timeout). Primarily the engine-side
   * fallback code for remote 504 failures (W2-Major 3 status table completion).
   */
  GATEWAY_TIMEOUT("KAILASH", 4009, "kailash.gateway_timeout", 504);

  private final String modulePrefix;
  private final int sequence;
  private final String messageKey;
  private final int httpStatus;

  KailashErrorCode(String modulePrefix, int sequence, String messageKey, int httpStatus) {
    this.modulePrefix = modulePrefix;
    this.sequence = sequence;
    this.messageKey = messageKey;
    this.httpStatus = httpStatus;
  }

  @Override
  public String modulePrefix() {
    return modulePrefix;
  }

  @Override
  public int sequence() {
    return sequence;
  }

  @Override
  public String messageKey() {
    return messageKey;
  }

  @Override
  public int httpStatus() {
    return httpStatus;
  }

  static {
    for (KailashErrorCode c : values()) {
      ErrorCodeRegistry.register(c);
    }
  }
}
