/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.app.web;

import com.wxcount.common.error.ErrorResponse;
import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.framework.web.GlobalExceptionHandler;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import tools.jackson.databind.exc.PropertyBindingException;

@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class UnknownFieldRestAdvice {

  private static final Logger LOG = LoggerFactory.getLogger(UnknownFieldRestAdvice.class);

  private final GlobalExceptionHandler fallback;

  public UnknownFieldRestAdvice(GlobalExceptionHandler fallback) {
    this.fallback = fallback;
  }

  @ExceptionHandler(HttpMessageNotReadableException.class)
  public ResponseEntity<ErrorResponse> handleMessageNotReadable(
      HttpMessageNotReadableException ex, HttpServletRequest request) {
    PropertyBindingException pbe = propertyBindingCause(ex);
    if (pbe == null) {

      return fallback.handleMessageNotReadable(ex, request);
    }

    String property = UnknownFieldMessages.sanitizeProperty(pbe.getPropertyName());
    LOG.warn(
        "[kailash] request body rejected: unknown field \"{}\" (method={} path={})",
        property,
        request.getMethod(),
        request.getRequestURI());
    return ResponseEntity.status(HttpStatus.BAD_REQUEST)
        .body(
            new ErrorResponse(
                SystemErrorCode.INVALID_ARGUMENT.code(),
                UnknownFieldMessages.unknownField(
                    property, pbe.getKnownPropertyIds(), UnknownFieldMessages.categoryOf(pbe)),
                SystemErrorCode.INVALID_ARGUMENT.messageKey(),
                null));
  }

  @SuppressWarnings("PMD.CompareObjectsWithEquals")
  private static PropertyBindingException propertyBindingCause(Throwable ex) {

    for (Throwable t = ex; t != null && t.getCause() != t; t = t.getCause()) {
      if (t instanceof PropertyBindingException pbe && pbe.getPropertyName() != null) {
        return pbe;
      }
    }
    return null;
  }
}
