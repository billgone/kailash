/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.mcp;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.BaseException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.UnauthorizedException;
import com.wxcount.framework.web.ValidationErrorCode;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.AuthContext.CurrentUser;
import com.wxcount.kailash.sdk.error.AuthErrorCode;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.ObjectMapper;

public final class McpToolSupport {

  public static final String CONTEXT_KEY = "kailash.currentUser";

  private static final Logger LOG = LoggerFactory.getLogger(McpToolSupport.class);

  private McpToolSupport() {}

  public static CallToolResult invoke(McpTransportContext context, Supplier<CallToolResult> body) {
    boolean setHere = false;
    try {
      try {
        AuthContext.get();
      } catch (UnauthorizedException e) {
        CurrentUser user = (CurrentUser) context.get(CONTEXT_KEY);
        if (user == null) {

          throw new UnauthorizedException(AuthErrorCode.UNAUTHENTICATED);
        }

        AuthContext.set(user);
        setHere = true;
      }
      return body.get();
    } catch (BaseException e) {
      return error(
          "ERROR "
              + e.getErrorCode().code()
              + " ("
              + e.getErrorCode().messageKey()
              + ")"
              + (e.getMessage() == null ? "" : ": " + e.getMessage()));
    } catch (Exception e) {
      LOG.warn("[kailash-mcp] tool call failed unexpectedly", e);

      return error("ERROR internal: unexpected failure, see server log");
    } finally {
      if (setHere) {
        AuthContext.clear();
      }
    }
  }

  public static void validate(Validator validator, Object dto) {
    Set<ConstraintViolation<Object>> violations = validator.validate(dto);
    if (!violations.isEmpty()) {
      String detail =
          violations.stream()
              .map(v -> v.getPropertyPath() + " " + v.getMessage())
              .sorted()
              .collect(Collectors.joining("; "));

      throw new BadRequestException(ValidationErrorCode.VALIDATION_FAILED, detail);
    }
  }

  public static CallToolResult ok(ObjectMapper mapper, Object value) {
    try {
      return CallToolResult.builder()
          .addTextContent(mapper.writeValueAsString(value))
          .isError(false)
          .build();
    } catch (Exception e) {
      throw new InternalErrorException(
          SystemErrorCode.JSON_SERIALIZE_ERROR, "[kailash-mcp] serialize tool result failed", e);
    }
  }

  public static CallToolResult error(String text) {
    return CallToolResult.builder().addTextContent(text).isError(true).build();
  }

  public static Map<String, Object> schema(Map<String, Object> properties, List<String> required) {
    return Map.of(
        "type",
        "object",
        "properties",
        properties,
        "required",
        required,
        "additionalProperties",
        false);
  }

  public static Map<String, Object> str(String description) {
    return Map.of("type", "string", "description", description);
  }

  public static Map<String, Object> integer(String description) {
    return Map.of("type", "integer", "description", description);
  }

  public static Map<String, Object> bool(String description) {
    return Map.of("type", "boolean", "description", description);
  }
}
