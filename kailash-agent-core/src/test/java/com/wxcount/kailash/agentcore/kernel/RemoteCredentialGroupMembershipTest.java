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
import com.wxcount.kailash.sdk.error.AuthErrorCode;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.slot.CredentialGroupInProgressException;
import com.wxcount.kailash.sdk.slot.CredentialGroupJoinDecision;
import com.wxcount.kailash.sdk.slot.CredentialGroupJoinResult;
import com.wxcount.kailash.sdk.slot.CredentialGroupLeaveResult;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RemoteCredentialGroupMembershipTest {

  private static final Duration TIMEOUT = Duration.ofSeconds(10);
  private static final JsonMapper MAPPER = JsonMapper.builder().build();

  private JsonRpcClient client;
  private PrometheusMeterRegistry registry;
  private RemoteCredentialGroupMembership membership;

  @BeforeEach
  void setUp() {
    client = mock(JsonRpcClient.class);
    registry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
    membership = new RemoteCredentialGroupMembership(client, registry);
  }

  @AfterEach
  void closeRegistry() {
    registry.close();
  }

  @Test
  void joinSendsGroupAndSlotIdentifiersAndDecodesResult() {
    when(client.invoke(eq("credentialGroup.join"), any(), eq(TIMEOUT)))
        .thenReturn(
            CompletableFuture.completedFuture(
                JsonRpcResponse.success(
                    1L,
                    Map.of(
                        "decision", "CREATE",
                        "username", "kg_user",
                        "password", "requested-pw",
                        "memberResourceNames", List.of()))));

    CredentialGroupJoinResult result = membership.join(17L, "slot-1", "requested-pw");

    assertThat(result.decision()).isEqualTo(CredentialGroupJoinDecision.CREATE);
    assertThat(result.username()).isEqualTo("kg_user");
    assertThat(result.password()).isEqualTo("requested-pw");
    ArgumentCaptor<Object> params = ArgumentCaptor.forClass(Object.class);
    verify(client).invoke(eq("credentialGroup.join"), params.capture(), eq(TIMEOUT));
    assertThat(params.getValue())
        .isEqualTo(
            Map.of(
                "credentialGroupId", 17L,
                "slotId", "slot-1",
                "requestedPassword", "requested-pw"));
    assertCallCount("join", "success", 1);
  }

  private void assertCallCount(String operation, String outcome, double count) {
    assertThat(
            registry
                .get("kailash.agent.credential-group.call")
                .tags("operation", operation, "outcome", outcome)
                .counter()
                .count())
        .isEqualTo(count);
    assertThat(
            registry
                .get("kailash.agent.credential-group.call")
                .tags("operation", operation, "outcome", outcome)
                .counter()
                .getId()
                .getTags())
        .extracting(io.micrometer.core.instrument.Tag::getKey)
        .containsExactlyInAnyOrder("operation", "outcome");
  }

  @Test
  void joinNullSuccessResultBecomesInternalError() {
    when(client.invoke(eq("credentialGroup.join"), any(), eq(TIMEOUT)))
        .thenReturn(CompletableFuture.completedFuture(JsonRpcResponse.success(6L, null)));

    assertThatThrownBy(() -> membership.join(23L, "slot-7", "requested-pw"))
        .isInstanceOf(InternalErrorException.class)
        .satisfies(
            error -> {
              InternalErrorException internal = (InternalErrorException) error;
              assertThat(internal.getErrorCode()).isEqualTo(KailashErrorCode.INTERNAL_ERROR);
            });
    assertCallCount("join", "internal_error", 1);
  }

  @ParameterizedTest
  @MethodSource("localFailures")
  void localBaseExceptionFromCompletedFutureIsRethrownUnchanged(BaseException failure) {
    when(client.invoke(eq("credentialGroup.join"), any(), eq(TIMEOUT)))
        .thenReturn(CompletableFuture.failedFuture(failure));

    assertThatThrownBy(() -> membership.join(24L, "slot-8", "requested-pw")).isSameAs(failure);
    assertCallCount(
        "join", failure.getHttpStatus() < 500 ? "business_rejection" : "internal_error", 1);
  }

  private static Stream<BaseException> localFailures() {
    return Stream.of(
        new BadRequestException(KailashErrorCode.INVALID_ARGUMENT, "local bad request"),
        new InternalErrorException(KailashErrorCode.INTERNAL_ERROR, "local internal error"));
  }

  @Test
  void confirmSendsGroupAndSlotIdentifiersAndAllowsNullGroupHex() {
    when(client.invoke(eq("credentialGroup.confirm"), any(), eq(TIMEOUT)))
        .thenReturn(CompletableFuture.completedFuture(JsonRpcResponse.success(2L, null)));

    membership.confirm(18L, "slot-2", "actual-pw", null);
    assertCallCount("confirm", "success", 1);

    ArgumentCaptor<Object> params = ArgumentCaptor.forClass(Object.class);
    verify(client).invoke(eq("credentialGroup.confirm"), params.capture(), eq(TIMEOUT));
    Map<?, ?> sent = (Map<?, ?>) params.getValue();
    assertThat(sent.get("credentialGroupId")).isEqualTo(18L);
    assertThat(sent.get("slotId")).isEqualTo("slot-2");
    assertThat(sent.get("actualPassword")).isEqualTo("actual-pw");
    assertThat(sent.containsKey("groupHex")).isTrue();
    assertThat(sent.get("groupHex")).isNull();
  }

  @Test
  void leaveSendsGroupAndSlotIdentifiersAndDecodesResult() {
    when(client.invoke(eq("credentialGroup.leave"), any(), eq(TIMEOUT)))
        .thenReturn(
            CompletableFuture.completedFuture(
                JsonRpcResponse.success(
                    3L, Map.of("last", false, "memberResourceNames", List.of("kg-other")))));

    CredentialGroupLeaveResult result = membership.leave(19L, "slot-3", true);

    assertThat(result.last()).isFalse();
    assertThat(result.memberResourceNames()).containsExactly("kg-other");
    ArgumentCaptor<Object> params = ArgumentCaptor.forClass(Object.class);
    verify(client).invoke(eq("credentialGroup.leave"), params.capture(), eq(TIMEOUT));
    assertThat(params.getValue())
        .isEqualTo(Map.of("credentialGroupId", 19L, "slotId", "slot-3", "accountCreated", true));
    assertCallCount("leave", "success", 1);
  }

  @Test
  void leaveNullSuccessResultBecomesInternalError() {
    when(client.invoke(eq("credentialGroup.leave"), any(), eq(TIMEOUT)))
        .thenReturn(CompletableFuture.completedFuture(JsonRpcResponse.success(7L, null)));

    assertThatThrownBy(() -> membership.leave(25L, "slot-9", true))
        .isInstanceOf(InternalErrorException.class)
        .satisfies(
            error -> {
              InternalErrorException internal = (InternalErrorException) error;
              assertThat(internal.getErrorCode()).isEqualTo(KailashErrorCode.INTERNAL_ERROR);
            });
    assertCallCount("leave", "internal_error", 1);
  }

  @Test
  void joinInProgressBecomesTransitionalConflict() {
    when(client.invoke(eq("credentialGroup.join"), any(), eq(TIMEOUT)))
        .thenReturn(
            CompletableFuture.completedFuture(
                JsonRpcResponse.success(
                    4L,
                    Map.of(
                        "decision", "IN_PROGRESS",
                        "username", "kg_user",
                        "memberResourceNames", List.of()))));

    assertThatThrownBy(() -> membership.join(20L, "slot-4", "requested-pw"))
        .isInstanceOf(CredentialGroupInProgressException.class)
        .satisfies(
            error -> {
              ConflictException conflict = (ConflictException) error;
              assertThat(conflict.getErrorCode()).isEqualTo(SlotErrorCode.SLOT_TRANSITIONAL);
            });
    assertCallCount("join", "business_rejection", 1);
  }

  @ParameterizedTest
  @MethodSource("applicationErrors")
  void applicationErrorStatusMapsToTypedException(
      int httpStatus, Class<? extends BaseException> exceptionType, ErrorCode expectedErrorCode) {
    when(client.invoke(eq("credentialGroup.join"), any(), eq(TIMEOUT)))
        .thenReturn(
            CompletableFuture.completedFuture(
                JsonRpcResponse.failure(
                    5L,
                    JsonRpcError.applicationError(
                        "remote rejected",
                        Map.of(
                            "httpStatus", httpStatus,
                            "messageKey", "remote.key",
                            "message", "remote rejected")))));

    assertThatThrownBy(() -> membership.join(21L, "slot-5", "requested-pw"))
        .isInstanceOf(exceptionType)
        .hasMessage("remote rejected")
        .satisfies(
            error -> {
              BaseException mapped = (BaseException) error;
              assertThat(mapped.getErrorCode()).isEqualTo(expectedErrorCode);
            });
    assertCallCount("join", httpStatus < 500 ? "business_rejection" : "internal_error", 1);
  }

  private static Stream<Arguments> applicationErrors() {
    return Stream.of(
        Arguments.of(400, BadRequestException.class, SlotErrorCode.SPEC_FIELD_INVALID),
        Arguments.of(403, ForbiddenException.class, AuthErrorCode.FORBIDDEN),
        Arguments.of(404, NotFoundException.class, SlotErrorCode.SLOT_NOT_FOUND),
        Arguments.of(409, ConflictException.class, SlotErrorCode.SLOT_TRANSITIONAL),
        Arguments.of(500, InternalErrorException.class, KailashErrorCode.INTERNAL_ERROR),
        Arguments.of(503, InternalErrorException.class, KailashErrorCode.INTERNAL_ERROR),
        Arguments.of(599, InternalErrorException.class, KailashErrorCode.INTERNAL_ERROR));
  }

  @Test
  void transportFailureUsesFixedMessageAndPreservesCause() {
    JsonRpcException cause =
        new JsonRpcException(
            IjsonrpcErrorCode.CONNECTION_FAILED, "sessionId=secret-session; disconnected");
    when(client.invoke(eq("credentialGroup.join"), any(), eq(TIMEOUT)))
        .thenReturn(CompletableFuture.failedFuture(cause));

    assertThatThrownBy(() -> membership.join(22L, "slot-6", "requested-pw"))
        .isInstanceOf(ServiceUnavailableException.class)
        .hasMessage("credential group RPC transport failed")
        .hasCause(cause)
        .satisfies(
            error -> {
              ServiceUnavailableException unavailable = (ServiceUnavailableException) error;
              assertThat(unavailable.getErrorCode())
                  .isEqualTo(KailashErrorCode.SERVICE_UNAVAILABLE);
            });
    assertCallCount("join", "disconnected", 1);
  }

  @Test
  void invokeTimeoutIsClassifiedByRpcErrorCode() {
    JsonRpcException cause = new JsonRpcException(IjsonrpcErrorCode.INVOKE_TIMEOUT, "deadline");
    when(client.invoke(eq("credentialGroup.join"), any(), eq(TIMEOUT)))
        .thenReturn(CompletableFuture.failedFuture(cause));

    assertThatThrownBy(() -> membership.join(22L, "slot-6", "requested-pw")).hasCause(cause);
    assertCallCount("join", "timeout", 1);
  }

  @Test
  void synchronousInvokeTimeoutIsAlsoClassifiedAsTimeout() {
    JsonRpcException cause = new JsonRpcException(IjsonrpcErrorCode.INVOKE_TIMEOUT, "deadline");
    when(client.invoke(eq("credentialGroup.join"), any(), eq(TIMEOUT))).thenThrow(cause);

    assertThatThrownBy(() -> membership.join(22L, "slot-6", "requested-pw")).hasCause(cause);
    assertCallCount("join", "timeout", 1);
  }

  @Test
  void noConnectionIsDisconnectedAndProtocolViolationIsInternalError() {
    JsonRpcException disconnected =
        new JsonRpcException(IjsonrpcErrorCode.NO_CONNECTION, "offline");
    JsonRpcException protocol = new JsonRpcException(IjsonrpcErrorCode.PROTOCOL_VIOLATION, "bad");
    when(client.invoke(eq("credentialGroup.join"), any(), eq(TIMEOUT)))
        .thenReturn(CompletableFuture.failedFuture(disconnected))
        .thenReturn(CompletableFuture.failedFuture(protocol));

    assertThatThrownBy(() -> membership.join(22L, "slot-a", "requested-pw"));
    assertThatThrownBy(() -> membership.join(22L, "slot-b", "requested-pw"));
    assertCallCount("join", "disconnected", 1);
    assertCallCount("join", "internal_error", 1);
  }
}
