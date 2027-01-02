/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agentcore.kernel;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.dto.PoolAction;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import tools.jackson.databind.JsonNode;

public final class PoolInstructionRules {

  private PoolInstructionRules() {}

  public static String poolResourceId(JsonNode payload) {
    JsonNode node = payload.get("poolResourceId");
    if (node == null || node.isNull()) {
      return null;
    }
    if (!node.isString() || node.asString().isBlank()) {
      throw invalid("poolResourceId must be a non-blank string when present");
    }
    return node.asString();
  }

  public static void validate(String operation, String slotId, JsonNode payload) {
    validate(
        new ShellRequest(
            slotId,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            poolAction(payload),
            poolResourceId(payload),
            poolGeneration(payload),
            poolAttempt(payload),
            text(payload, "poolNextSchema"),
            text(payload, "poolNextRole"),
            text(payload, "poolNextPassword"),
            text(payload, "poolPrepareEndpoint"),
            text(payload, "poolPreparePoolEndpoint")),
        operation);
  }

  public static void validate(ShellRequest request, String operation) {
    String resourceId = request.poolResourceId();
    if (resourceId == null) {
      requireAbsent(request.poolPrepareEndpoint(), "poolPrepareEndpoint");
      requireAbsent(request.poolPreparePoolEndpoint(), "poolPreparePoolEndpoint");
      requireAbsent(request.poolAction(), "poolAction");
      requireAbsent(request.poolGeneration(), "poolGeneration");
      requireAbsent(request.poolAttempt(), "poolAttempt");
      requireAbsent(request.poolNextSchema(), "poolNextSchema");
      requireAbsent(request.poolNextRole(), "poolNextRole");
      requireAbsent(request.poolNextPassword(), "poolNextPassword");
      return;
    }
    validatePooledIdentity(request, resourceId, operation);
    validatePooledOperation(request, operation);
  }

  private static void validatePooledIdentity(
      ShellRequest request, String resourceId, String operation) {
    if (resourceId.isBlank()) {
      throw invalid("poolResourceId must be a non-blank string");
    }
    if ((request.poolPrepareEndpoint() == null) != (request.poolPreparePoolEndpoint() == null)) {
      throw invalid("poolPrepareEndpoint and poolPreparePoolEndpoint must be provided together");
    }
    if (request.poolPrepareEndpoint() != null
        && (request.poolPrepareEndpoint().isBlank()
            || request.poolPreparePoolEndpoint().isBlank())) {
      throw invalid("pool cleanup endpoints must be non-blank when present");
    }
    if ("PROVISION".equals(operation)) {
      if (request.poolGeneration() == null || request.poolAttempt() == null) {
        throw invalid("poolGeneration and poolAttempt are required for pooled PROVISION");
      }
      if (request.poolGeneration() < 0) {
        throw invalid("poolGeneration must be >= 0 for pooled PROVISION");
      }
      if (request.poolAttempt() < 1) {
        throw invalid("poolAttempt must be >= 1 for pooled PROVISION");
      }
      return;
    }
    if (request.poolGeneration() == null || request.poolGeneration() < 0) {
      throw invalid("poolGeneration is required and must be >= 0 for pooled instructions");
    }
    if (request.poolAttempt() == null || request.poolAttempt() < 1) {
      throw invalid("poolAttempt is required and must be >= 1 for pooled instructions");
    }
  }

  private static void validatePooledOperation(ShellRequest request, String operation) {
    switch (operation) {
      case "ACQUIRE" -> {
        requireAbsent(request.poolPrepareEndpoint(), "poolPrepareEndpoint");
        requireAbsent(request.poolPreparePoolEndpoint(), "poolPreparePoolEndpoint");
        requireAbsent(request.poolAction(), "poolAction");
        requireNextGeneration(request);
      }
      case "PROVISION" -> {
        requireAbsent(request.poolPrepareEndpoint(), "poolPrepareEndpoint");
        requireAbsent(request.poolPreparePoolEndpoint(), "poolPreparePoolEndpoint");
        requireAbsent(request.poolAction(), "poolAction");
        requireAbsent(request.poolNextSchema(), "poolNextSchema");
        requireAbsent(request.poolNextRole(), "poolNextRole");
        requireAbsent(request.poolNextPassword(), "poolNextPassword");
      }
      case "DEPROVISION" -> validatePooledDeprovision(request);
      default -> throw invalid("pool fields are not allowed for operation " + operation);
    }
  }

  private static void validatePooledDeprovision(ShellRequest request) {
    PoolAction action = request.poolAction();
    if (action == null) {
      throw invalid("poolAction is required for pooled DEPROVISION");
    }
    if (action == PoolAction.RECYCLE) {
      requireNextGeneration(request);
    } else if (action == PoolAction.DISCARD) {
      boolean hasSchema = request.poolNextSchema() != null;
      boolean hasRole = request.poolNextRole() != null;
      boolean hasPassword = request.poolNextPassword() != null;
      if (hasSchema != hasRole || hasSchema != hasPassword) {
        throw invalid("DISCARD next-generation fields must be provided together or all absent");
      }
    } else {
      requireAbsent(request.poolNextSchema(), "poolNextSchema");
      requireAbsent(request.poolNextRole(), "poolNextRole");
      requireAbsent(request.poolNextPassword(), "poolNextPassword");
    }
  }

  public static void validate(SeedRequest request) {
    validate(request, "PROVISION");
  }

  public static void validate(SeedRequest request, String operation) {
    validate(
        new ShellRequest(
            request.slotId(),
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            request.poolResourceId(),
            request.poolGeneration(),
            request.poolAttempt(),
            null,
            null,
            null),
        operation);
  }

  public static void acceptSequence(
      PoolSequenceTracker tracker,
      String operation,
      String resourceId,
      Long generation,
      Long attempt) {
    tracker.accept(resourceId, generation, attempt, operation);
  }

  private static PoolAction poolAction(JsonNode payload) {
    JsonNode node = payload.get("poolAction");
    if (node == null || node.isNull()) {
      return null;
    }
    if (!node.isString()) {
      throw invalid("poolAction must be a string when present");
    }
    try {
      return PoolAction.valueOf(node.asString());
    } catch (IllegalArgumentException exception) {
      throw invalid("unknown poolAction: " + node.asString());
    }
  }

  private static Long poolGeneration(JsonNode payload) {
    JsonNode node = payload.get("poolGeneration");
    if (node == null || node.isNull()) {
      return null;
    }
    if (!node.isIntegralNumber() || !node.canConvertToLong()) {
      throw invalid("poolGeneration must be an integer when present");
    }
    return node.longValue();
  }

  private static Long poolAttempt(JsonNode payload) {
    JsonNode node = payload.get("poolAttempt");
    if (node == null || node.isNull()) {
      return null;
    }
    if (!node.isIntegralNumber() || !node.canConvertToLong()) {
      throw invalid("poolAttempt must be an integer when present");
    }
    return node.longValue();
  }

  private static String text(JsonNode payload, String field) {
    JsonNode node = payload.get(field);
    if (node == null || node.isNull()) {
      return null;
    }
    if (!node.isString()) {
      throw invalid(field + " must be a string when present");
    }
    return node.asString();
  }

  private static void requireNextGeneration(ShellRequest request) {
    requireNonBlank(request.poolNextSchema(), "poolNextSchema");
    requireNonBlank(request.poolNextRole(), "poolNextRole");
    requireNonBlank(request.poolNextPassword(), "poolNextPassword");
  }

  private static void requireNonBlank(String value, String field) {
    if (value == null || value.isBlank()) {
      throw invalid(field + " is required for this pooled instruction");
    }
  }

  private static void requireAbsent(Object value, String field) {
    if (value != null) {
      throw invalid(field + " is not allowed for this instruction");
    }
  }

  private static BadRequestException invalid(String detail) {
    return new BadRequestException(KailashErrorCode.INVALID_ARGUMENT, detail);
  }
}
