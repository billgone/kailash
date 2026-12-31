/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.remote;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.wxcount.common.exception.BaseException;
import com.wxcount.common.exception.BusinessException;
import com.wxcount.common.exception.ConflictException;
import com.wxcount.common.exception.ForbiddenException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.common.exception.ServiceUnavailableException;
import com.wxcount.common.exception.UnauthorizedException;
import com.wxcount.kailash.sdk.error.AuthErrorCode;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.slot.CredentialGroupInProgressException;

public final class RemoteErrors {

  private RemoteErrors() {}

  public static BaseException toException(int httpStatus, String messageKey, String message) {
    return switch (httpStatus) {
      case 401 -> new UnauthorizedException(AuthErrorCode.UNAUTHENTICATED, message);
      case 403 -> new ForbiddenException(AuthErrorCode.FORBIDDEN, message);
      case 404 -> new NotFoundException(SlotErrorCode.SLOT_NOT_FOUND, message);
      case 409 -> new ConflictException(SlotErrorCode.SLOT_STATE_CONFLICT, message);
      case 410 -> new BusinessException(SlotErrorCode.SLOT_TTL_EXPIRED, message);
      default -> new ServiceUnavailableException(KailashErrorCode.SERVICE_UNAVAILABLE, message);
    };
  }

  public static ErrorPayload fromException(Throwable throwable) {
    if (throwable instanceof BaseException exception) {
      return new ErrorPayload(
          exception.getHttpStatus(),
          exception.getErrorCode().messageKey(),
          exception.getMessage(),
          exception.getArgs(),
          exception instanceof CredentialGroupInProgressException ? Boolean.TRUE : null);
    }
    return new ErrorPayload(
        500, throwable.getClass().getName(), throwable.getMessage(), null, null);
  }

  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record ErrorPayload(
      int httpStatus,
      String messageKey,
      String message,
      Object[] args,
      Boolean credentialGroupInProgress) {}
}
