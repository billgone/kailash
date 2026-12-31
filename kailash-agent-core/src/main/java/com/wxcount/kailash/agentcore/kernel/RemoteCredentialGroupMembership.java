/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agentcore.kernel;

import com.wxcount.common.error.ErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.BaseException;
import com.wxcount.common.exception.ConflictException;
import com.wxcount.common.exception.ForbiddenException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.common.exception.ServiceUnavailableException;
import com.wxcount.ijsonrpc.IjsonrpcErrorCode;
import com.wxcount.ijsonrpc.JsonRpcClient;
import com.wxcount.ijsonrpc.JsonRpcError;
import com.wxcount.ijsonrpc.JsonRpcException;
import com.wxcount.ijsonrpc.JsonRpcResponse;
import com.wxcount.kailash.cdprelay.remote.RemoteErrors;
import com.wxcount.kailash.sdk.error.AuthErrorCode;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.slot.CredentialGroupInProgressException;
import com.wxcount.kailash.sdk.slot.CredentialGroupJoinDecision;
import com.wxcount.kailash.sdk.slot.CredentialGroupJoinResult;
import com.wxcount.kailash.sdk.slot.CredentialGroupLeaveResult;
import com.wxcount.kailash.sdk.slot.CredentialGroupMembership;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletionException;
import java.util.function.Supplier;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

public final class RemoteCredentialGroupMembership implements CredentialGroupMembership {

  private static final Duration INVOKE_TIMEOUT = Duration.ofSeconds(10);
  private static final String TRANSPORT_FAILURE_MESSAGE = "credential group RPC transport failed";
  private static final ObjectMapper MAPPER = JsonMapper.builder().build();

  private final JsonRpcClient client;
  private final PrometheusMeterRegistry registry;

  public RemoteCredentialGroupMembership(JsonRpcClient client, PrometheusMeterRegistry registry) {
    this.client = client;
    this.registry = registry;
  }

  @Override
  public CredentialGroupJoinResult join(
      long credentialGroupId, String slotId, String requestedPassword) {
    return timed(
        "join",
        () -> {
          JsonRpcResponse response =
              invoke(
                  "credentialGroup.join",
                  Map.of(
                      "credentialGroupId", credentialGroupId,
                      "slotId", slotId,
                      "requestedPassword", requestedPassword));
          Object result = requireResult(response);
          if (result == null) {
            throw new InternalErrorException(
                KailashErrorCode.INTERNAL_ERROR, "credential group join RPC returned no result");
          }
          CredentialGroupJoinResult joinResult =
              MAPPER.convertValue(result, CredentialGroupJoinResult.class);
          if (joinResult.decision() == CredentialGroupJoinDecision.IN_PROGRESS) {
            throw new CredentialGroupInProgressException(credentialGroupId, slotId);
          }
          return joinResult;
        });
  }

  @Override
  @SuppressWarnings("PMD.UseConcurrentHashMap")
  public void confirm(
      long credentialGroupId, String slotId, String actualPassword, String groupHex) {
    timed(
        "confirm",
        () -> {
          Map<String, Object> params = new HashMap<>();
          params.put("credentialGroupId", credentialGroupId);
          params.put("slotId", slotId);
          params.put("actualPassword", actualPassword);
          params.put("groupHex", groupHex);
          requireResult(invoke("credentialGroup.confirm", params));
          return null;
        });
  }

  @Override
  public CredentialGroupLeaveResult leave(
      long credentialGroupId, String slotId, boolean accountCreated) {
    return timed(
        "leave",
        () -> {
          JsonRpcResponse response =
              invoke(
                  "credentialGroup.leave",
                  Map.of(
                      "credentialGroupId", credentialGroupId,
                      "slotId", slotId,
                      "accountCreated", accountCreated));
          Object result = requireResult(response);
          if (result == null) {
            throw new InternalErrorException(
                KailashErrorCode.INTERNAL_ERROR, "credential group leave RPC returned no result");
          }
          return MAPPER.convertValue(result, CredentialGroupLeaveResult.class);
        });
  }

  private <T> T timed(String operation, Supplier<T> action) {
    String outcome = "success";
    try {
      return action.get();
    } catch (RuntimeException failure) {
      outcome = outcomeOf(failure);
      throw failure;
    } finally {
      registry
          .counter(
              "kailash.agent.credential-group.call", "operation", operation, "outcome", outcome)
          .increment();
    }
  }

  private static String outcomeOf(RuntimeException failure) {
    if (!(failure instanceof BaseException exception)) {
      return "internal_error";
    }
    int status = exception.getHttpStatus();
    if (status >= 400 && status < 500) {
      return "business_rejection";
    }
    Throwable cause = exception.getCause();
    if (!(cause instanceof JsonRpcException rpcFailure)) {
      return "internal_error";
    }
    ErrorCode rpcCode = rpcFailure.getErrorCode();
    if (rpcCode == IjsonrpcErrorCode.INVOKE_TIMEOUT) {
      return "timeout";
    }
    if (rpcCode == IjsonrpcErrorCode.CONNECTION_FAILED
        || rpcCode == IjsonrpcErrorCode.NO_CONNECTION) {
      return "disconnected";
    }
    return "internal_error";
  }

  private JsonRpcResponse invoke(String method, Map<String, Object> params) {
    try {
      return client.invoke(method, params, INVOKE_TIMEOUT).join();
    } catch (CompletionException e) {
      Throwable cause = e.getCause();
      if (cause instanceof BaseException exception && !(cause instanceof JsonRpcException)) {
        throw exception;
      }
      throw new ServiceUnavailableException(
          KailashErrorCode.SERVICE_UNAVAILABLE, TRANSPORT_FAILURE_MESSAGE, cause);
    } catch (JsonRpcException e) {
      throw new ServiceUnavailableException(
          KailashErrorCode.SERVICE_UNAVAILABLE, TRANSPORT_FAILURE_MESSAGE, e);
    }
  }

  private static Object requireResult(JsonRpcResponse response) {
    if (response == null) {
      throw new InternalErrorException(
          KailashErrorCode.INTERNAL_ERROR, "credential group RPC returned no response");
    }
    JsonRpcError error = response.error();
    if (error != null) {
      throw remoteException(error);
    }
    return response.result();
  }

  private static BaseException remoteException(JsonRpcError error) {
    JsonNode data = MAPPER.valueToTree(error.data());
    int status = data.path("httpStatus").canConvertToInt() ? data.path("httpStatus").asInt() : 500;
    String message =
        data.path("message").isString() ? data.path("message").asString() : error.message();
    return switch (status) {
      case 400 -> new BadRequestException(SlotErrorCode.SPEC_FIELD_INVALID, message);
      case 403 -> new ForbiddenException(AuthErrorCode.FORBIDDEN, message);
      case 404 -> new NotFoundException(SlotErrorCode.SLOT_NOT_FOUND, message);
      case 409 -> new ConflictException(SlotErrorCode.SLOT_TRANSITIONAL, message);
      default -> {
        if (status >= 500 && status <= 599) {
          yield new InternalErrorException(KailashErrorCode.INTERNAL_ERROR, message);
        }
        yield RemoteErrors.toException(
            status, KailashErrorCode.SERVICE_UNAVAILABLE.messageKey(), message);
      }
    };
  }
}
