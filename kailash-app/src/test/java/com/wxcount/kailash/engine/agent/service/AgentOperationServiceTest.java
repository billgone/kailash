/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.service;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wxcount.common.error.ErrorCode;
import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadGatewayException;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.BaseException;
import com.wxcount.common.exception.BusinessException;
import com.wxcount.common.exception.ConflictException;
import com.wxcount.common.exception.ForbiddenException;
import com.wxcount.common.exception.GatewayTimeoutException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.common.exception.RateLimitException;
import com.wxcount.common.exception.ServiceUnavailableException;
import com.wxcount.common.exception.UnauthorizedException;
import com.wxcount.common.exception.UnprocessableEntityException;
import com.wxcount.ijsonrpc.IjsonrpcErrorCode;
import com.wxcount.ijsonrpc.JsonRpcError;
import com.wxcount.ijsonrpc.JsonRpcException;
import com.wxcount.ijsonrpc.JsonRpcResponse;
import com.wxcount.ijsonrpc.JsonRpcServer;
import com.wxcount.kailash.agentcore.contract.AgentMessages;
import com.wxcount.kailash.agentcore.kernel.AgentSnapshotReconciler;
import com.wxcount.kailash.agentcore.kernel.AgentStripeExecutor;
import com.wxcount.kailash.agentcore.kernel.FileSystemSnapshotStore;
import com.wxcount.kailash.engine.agent.AgentOperationProperties;
import com.wxcount.kailash.engine.agent.dispatch.AgentSlotDriverResolver;
import com.wxcount.kailash.engine.agent.dispatch.EmbeddedAgentProperties;
import com.wxcount.kailash.engine.agent.repository.OperationEntity;
import com.wxcount.kailash.engine.agent.repository.OperationRepository;
import com.wxcount.kailash.engine.audit.repository.AuditEventRepository;
import com.wxcount.kailash.engine.audit.service.AuditEventRecord;
import com.wxcount.kailash.engine.audit.service.AuditService;
import com.wxcount.kailash.engine.observability.KailashMetrics;
import com.wxcount.kailash.engine.pool.PoolProperties;
import com.wxcount.kailash.engine.slot.EngineTestConnection;
import com.wxcount.kailash.engine.slot.EngineTestSlotSpec;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.engine.slot.repository.SlotRepository;
import com.wxcount.kailash.engine.slot.repository.SnapshotRepository;
import com.wxcount.kailash.engine.slot.service.AcquireRecoveryException;
import com.wxcount.kailash.sdk.audit.AuditEventType;
import com.wxcount.kailash.sdk.audit.TriggerSource;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.error.AgentErrorCode;
import com.wxcount.kailash.sdk.error.AuthErrorCode;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.slot.CredentialGroupInProgressException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.ResourceBundle;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import static com.wxcount.kailash.engine.agent.repository.OperationEntity.OperationStatus;
import static com.wxcount.kailash.engine.agent.repository.OperationEntity.OperationType;
import static com.wxcount.kailash.engine.observability.ElapsedMillisMatchers.elapsedPhaseMillis;
import static com.wxcount.kailash.engine.observability.ElapsedMillisMatchers.elapsedPhaseMillisAtLeast;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AgentOperationServiceTest {

  private static final String AGENT_A = "agent-a";
  private static final String AGENT_B = "agent-b";
  private static final String INSTANCE = "pg-a";
  private static final String SLOT_ID = "slot-1";
  private static final JsonMapper JSON = JsonMapper.builder().build();

  private final Map<String, OperationEntity> operations = new ConcurrentHashMap<>();
  private final AtomicInteger ids = new AtomicInteger();

  private final List<OperationStatus> statusesAtSave = new ArrayList<>();

  private final ExecutorService executor = Executors.newSingleThreadExecutor();

  private OperationRepository repository;
  private SlotRepository slotRepository;
  private SnapshotRepository snapshotRepository;
  private AgentOperationProperties properties;
  private PoolProperties poolProperties;
  private AuditService auditService;
  private AuditEventRepository auditEventRepository;
  private JsonRpcServer jsonRpcServer;
  private KailashMetrics metrics;
  private AgentOperationService service;

  @BeforeEach
  void setUp() {
    repository = mock(OperationRepository.class);
    slotRepository = mock(SlotRepository.class);
    snapshotRepository = mock(SnapshotRepository.class);
    auditService = mock(AuditService.class);
    auditEventRepository = mock(AuditEventRepository.class);
    jsonRpcServer = mock(JsonRpcServer.class);
    metrics = mock(KailashMetrics.class);
    stubRepository();
    stubInvokeIncomplete();
    properties = new AgentOperationProperties();
    properties.setOperationTimeout(Duration.ofSeconds(2));
    poolProperties = new PoolProperties();
    newService();
  }

  @AfterEach
  void stopExecutor() throws InterruptedException {
    executor.shutdownNow();
    executor.awaitTermination(5, TimeUnit.SECONDS);
  }

  @Test
  void executeAndAwaitWritesSentThenFinalizes() {
    String resultJson = "{\"resourceName\":\"kg-acquire\",\"credentials\":{\"token\":\"secret\"}}";
    when(jsonRpcServer.invoke(eq(AGENT_A), eq("slot.acquire"), any(), any(Duration.class), any()))
        .thenReturn(successResponse(resultJson));

    String result =
        service.executeAndAwait("acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null));

    assertThat(result).isEqualTo(resultJson);
    assertThat(statusesAtSave).containsExactly(OperationStatus.SENT);
    OperationEntity operation = onlyOperation();
    assertThat(operation.getId()).startsWith("op-");
    assertThat(operation.getOp()).isEqualTo(OperationType.ACQUIRE);
    assertThat(operation.getAgentId()).isEqualTo(AGENT_A);
    assertThat(operation.getInstanceName()).isEqualTo(INSTANCE);
    assertThat(operation.getCreatedAt()).isNotNull();
    assertThat(operation.getStatus()).isEqualTo(OperationStatus.SUCCEEDED);
    assertThat(operation.getResult()).isEqualTo(resultJson);
    assertThat(operation.getFinishedAt()).isNotNull();

    ArgumentCaptor<Object> params = ArgumentCaptor.forClass(Object.class);
    verify(jsonRpcServer)
        .invoke(
            eq(AGENT_A),
            eq("slot.acquire"),
            params.capture(),
            eq(Duration.ofSeconds(2)),
            eq(operation.getId()));
    JsonNode paramsNode = JSON.valueToTree(params.getValue());
    assertThat(paramsNode.get("operationId").asString()).isEqualTo(operation.getId());
    assertThat(paramsNode.get("slotId").asString()).isEqualTo(SLOT_ID);
    assertThat(paramsNode.get("instanceName").asString()).isEqualTo(INSTANCE);
    assertThat(paramsNode.get("payload").asString()).isEqualTo(acquirePayload(null));

    InOrder writeBeforeAck = inOrder(repository, jsonRpcServer);
    writeBeforeAck
        .verify(repository)
        .complete(
            eq(operation.getId()),
            any(),
            eq(OperationStatus.SUCCEEDED),
            eq(resultJson),
            any(Instant.class));
    writeBeforeAck.verify(jsonRpcServer).sendResultAck(AGENT_A, operation.getId());
    verify(metrics)
        .recordAgentOperation(
            eq("ACQUIRE"), eq("dispatch"), eq("success"), elapsedPhaseMillis(), eq("none"));
    verify(metrics)
        .recordAgentOperation(
            eq("ACQUIRE"), eq("result"), eq("success"), elapsedPhaseMillis(), eq("none"));
  }

  @Test
  void pooledRecycleUsesDedicatedTimeoutAndKeepsJournalIdsWithinColumnLimits() {
    poolProperties.getOperationTimeouts().setPoolRecycle(Duration.ofSeconds(900));
    when(jsonRpcServer.invoke(eq(AGENT_A), eq("slot.deprovision"), any(), any(), any()))
        .thenReturn(successResponse(null));
    String payload =
        "{\"category\":\"postgresql\",\"requestId\":\"req-recycle\",\"resourceName\":\"kp_old\","
            + "\"poolResourceId\":\"pool-recycle\",\"poolGeneration\":4,\"poolAttempt\":2,"
            + "\"poolAction\":\"RECYCLE\",\"poolNextSchema\":\"kp_next\","
            + "\"poolNextRole\":\"kp_role\",\"poolNextPassword\":\"next-secret\"}";

    Logger logger = (Logger) LoggerFactory.getLogger(AgentOperationService.class);
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    logger.addAppender(appender);
    try {
      service.executeAndAwait("deprovision", "pool-recycle", AGENT_A, INSTANCE, payload);
    } finally {
      logger.detachAppender(appender);
      appender.stop();
    }

    assertThat(appender.list)
        .extracting(ILoggingEvent::getFormattedMessage)
        .filteredOn(message -> message.contains("dispatch"))
        .anySatisfy(
            message -> assertThat(message).contains("requestId=req-recycle", "poolAction=RECYCLE"))
        .noneSatisfy(message -> assertThat(message).contains("next-secret"));

    OperationEntity operation = onlyOperation();
    assertThat(operation.getId()).startsWith("op-").hasSizeLessThanOrEqualTo(32);
    assertThat(operation.getSlotId()).isEqualTo("pool-recycle");
    verify(jsonRpcServer)
        .invoke(
            eq(AGENT_A),
            eq("slot.deprovision"),
            any(),
            eq(Duration.ofSeconds(900)),
            eq(operation.getId()));
    assertThat(poolProperties.getWorker().getClaimLease()).isEqualTo(Duration.ofSeconds(960));
    verify(metrics)
        .recordAgentOperation(
            eq("DEPROVISION"), eq("dispatch"), eq("success"), elapsedPhaseMillis(), eq("RECYCLE"));
    verify(metrics)
        .recordAgentOperation(
            eq("DEPROVISION"), eq("result"), eq("success"), elapsedPhaseMillis(), eq("RECYCLE"));
  }

  @Test
  void executeAndAwaitDeprovisionFinalizesUnderCompensationLock() {
    when(jsonRpcServer.invoke(
            eq(AGENT_A), eq("slot.deprovision"), any(), any(Duration.class), any()))
        .thenReturn(successResponse("{}"));

    String result =
        service.executeAndAwait(
            "deprovision", SLOT_ID, AGENT_A, INSTANCE, deprovisionPayload("kg-real", false));

    assertThat(result).isEqualTo("{}");
    OperationEntity operation = onlyOperation();
    assertThat(operation.getOp()).isEqualTo(OperationType.DEPROVISION);
    assertThat(operation.getStatus()).isEqualTo(OperationStatus.SUCCEEDED);
    verify(jsonRpcServer).sendResultAck(AGENT_A, operation.getId());
  }

  @Test
  void journalFailureRecordsFailedDispatchWithoutResultTiming() {
    IllegalStateException databaseDown = new IllegalStateException("database-down");
    when(repository.save(any(OperationEntity.class))).thenThrow(databaseDown);

    assertThatThrownBy(
            () ->
                service.executeAndAwait(
                    "acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
        .isSameAs(databaseDown);

    verify(metrics)
        .recordAgentOperation(
            eq("ACQUIRE"), eq("dispatch"), eq("failure"), elapsedPhaseMillis(), eq("none"));
    verify(metrics, never())
        .recordAgentOperation(eq("ACQUIRE"), eq("result"), anyString(), anyLong(), eq("none"));
    verifyNoInteractions(jsonRpcServer);
  }

  @Test
  void executeAndAwaitFinalizesVoidResultAsSucceededWithNullResult() {
    when(jsonRpcServer.invoke(anyString(), anyString(), any(), any(Duration.class), any()))
        .thenReturn(successResponse(null));

    String result =
        service.executeAndAwait("provision", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null));

    assertThat(result).isNull();
    assertThat(onlyOperation().getStatus()).isEqualTo(OperationStatus.SUCCEEDED);
    assertThat(onlyOperation().getResult()).isNull();
  }

  @Test
  void executeAndAwaitThrowsOnFailure() {
    when(jsonRpcServer.invoke(anyString(), anyString(), any(), any(Duration.class), any()))
        .thenReturn(failureResponse(404, "kailash.slot.not_found", "slot missing"));

    assertThatThrownBy(
            () ->
                service.executeAndAwait(
                    "acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
        .isInstanceOf(NotFoundException.class)
        .hasMessage("slot missing");

    OperationEntity operation = onlyOperation();
    assertThat(operation.getStatus()).isEqualTo(OperationStatus.FAILED);
    assertThat(operation.getResult())
        .isEqualTo(
            "{\"error\":{\"httpStatus\":404,\"messageKey\":\"kailash.slot.not_found\","
                + "\"message\":\"slot missing\"}}");
    assertThat(operation.getFinishedAt()).isNotNull();

    verify(jsonRpcServer).sendResultAck(AGENT_A, operation.getId());
    verify(metrics)
        .recordAgentOperation(
            eq("ACQUIRE"), eq("dispatch"), eq("success"), elapsedPhaseMillis(), eq("none"));
    verify(metrics)
        .recordAgentOperation(
            eq("ACQUIRE"), eq("result"), eq("failure"), elapsedPhaseMillis(), eq("none"));
  }

  @Test
  void executeAndAwaitRebuildsMarkedCredentialGroupInProgress() {
    when(jsonRpcServer.invoke(anyString(), anyString(), any(), any(Duration.class), any()))
        .thenReturn(credentialGroupInProgressResponse());

    assertThatThrownBy(
            () ->
                service.executeAndAwait(
                    "acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
        .isInstanceOfSatisfying(
            CredentialGroupInProgressException.class,
            failure -> {
              assertThat(failure.getErrorCode()).isEqualTo(SlotErrorCode.SLOT_TRANSITIONAL);
              assertThat(failure.getMessage())
                  .isEqualTo("credential group 17 is creating or releasing");
            });
    assertThat(onlyOperation().getStatus()).isEqualTo(OperationStatus.FAILED);
  }

  @Test
  void executeAndAwaitKeepsLegacyUnmarkedTransitionalAsOrdinaryConflict() {
    when(jsonRpcServer.invoke(anyString(), anyString(), any(), any(Duration.class), any()))
        .thenReturn(failureResponse(409, "kailash.slot.transitional", "legacy conflict"));

    assertThatThrownBy(
            () ->
                service.executeAndAwait(
                    "acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
        .isInstanceOf(ConflictException.class)
        .isNotInstanceOf(CredentialGroupInProgressException.class)
        .hasMessage("legacy conflict");
  }

  @Test
  void failureResponseWithoutErrorDataFailsFast() {
    when(jsonRpcServer.invoke(anyString(), anyString(), any(), any(Duration.class), any()))
        .thenReturn(
            CompletableFuture.completedFuture(
                JsonRpcResponse.failure(1L, new JsonRpcError(-32000, "peer error", null))));

    assertThatThrownBy(
            () ->
                service.executeAndAwait(
                    "acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("FAILED rpc error.data");
  }

  @Test
  void responseTooLargeWithoutSizeDataFailsFast() {
    assertMalformedChannelError(
        new JsonRpcError(JsonRpcError.RESPONSE_TOO_LARGE, "too large", null),
        "RESPONSE_TOO_LARGE error.data must be an object");
  }

  @Test
  void responseTooLargeWithNonNumericSizeFailsFast() {
    assertMalformedChannelError(
        new JsonRpcError(
            JsonRpcError.RESPONSE_TOO_LARGE, "too large", Map.of("bytes", "x", "limit", 1)),
        "RESPONSE_TOO_LARGE error.data bytes/limit must be numbers");
  }

  @Test
  void requestTooLargeWithoutSizeDataFailsFast() {
    assertMalformedChannelError(
        new JsonRpcError(JsonRpcError.REQUEST_TOO_LARGE, "too large", null),
        "REQUEST_TOO_LARGE error.data must be an object");
  }

  @Test
  void requestTooLargeWithNonNumericSizeFailsFast() {
    assertMalformedChannelError(
        new JsonRpcError(
            JsonRpcError.REQUEST_TOO_LARGE, "too large", Map.of("bytes", 1, "limit", "x")),
        "REQUEST_TOO_LARGE error.data bytes/limit must be numbers");
  }

  private void assertMalformedChannelError(JsonRpcError error, String expected) {
    when(jsonRpcServer.invoke(anyString(), anyString(), any(), any(Duration.class), any()))
        .thenReturn(CompletableFuture.completedFuture(JsonRpcResponse.failure(1L, error)));
    assertThatThrownBy(
            () ->
                service.executeAndAwait(
                    "acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining(expected);
  }

  @Test
  void invokeOnDisconnectedAgentFailsFast() {
    when(jsonRpcServer.invoke(anyString(), anyString(), any(), any(Duration.class), any()))
        .thenReturn(rpcFailure(IjsonrpcErrorCode.NO_CONNECTION));

    assertThatThrownBy(
            () ->
                service.executeAndAwait(
                    "acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
        .isInstanceOf(ServiceUnavailableException.class)
        .satisfies(
            exception ->
                assertThat(((ServiceUnavailableException) exception).getErrorCode())
                    .isEqualTo(AgentErrorCode.DISCONNECTED))
        .hasMessageContaining("agent not connected");

    assertThat(operations).isEmpty();
    verify(jsonRpcServer, never()).sendResultAck(anyString(), anyString());
  }

  @Test
  void invokeMessageTooLargeFailsFastWith422AndDeletesJournal() {

    JsonRpcException oversizedRequest =
        rpcFailureWithSize(IjsonrpcErrorCode.MESSAGE_TOO_LARGE, 9_000L, 8_388_608L);
    when(jsonRpcServer.invoke(anyString(), anyString(), any(), any(Duration.class), any()))
        .thenReturn(CompletableFuture.failedFuture(oversizedRequest));

    assertThatThrownBy(
            () ->
                service.executeAndAwait(
                    "acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
        .isInstanceOf(UnprocessableEntityException.class)
        .satisfies(
            exception -> {
              BaseException failure = (BaseException) exception;
              assertThat(failure.getErrorCode()).isEqualTo(AgentErrorCode.AGENT_MESSAGE_TOO_LARGE);
              assertThat(((Number) failure.getArgs()[0]).longValue()).isEqualTo(9_000L);
              assertThat(((Number) failure.getArgs()[1]).longValue()).isEqualTo(8_388_608L);

              assertThat(failure.getArgs()[2]).isEqualTo("ACQUIRE");
            });

    assertThat(operations).isEmpty();
    verify(jsonRpcServer, never()).sendResultAck(anyString(), anyString());
  }

  @Test
  void inboundResponseTooLargeMapsTo502FinalizesJournalAndAcks() {

    JsonRpcException oversizedResponse =
        rpcFailureWithSize(IjsonrpcErrorCode.RESPONSE_TOO_LARGE, 9_000L, 8_388_608L);
    when(jsonRpcServer.invoke(anyString(), anyString(), any(), any(Duration.class), any()))
        .thenReturn(CompletableFuture.failedFuture(oversizedResponse));

    assertThatThrownBy(
            () ->
                service.executeAndAwait(
                    "probe_logs", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
        .isInstanceOf(BadGatewayException.class)
        .satisfies(
            exception -> {
              BaseException failure = (BaseException) exception;
              assertThat(failure.getErrorCode()).isEqualTo(AgentErrorCode.AGENT_RESPONSE_TOO_LARGE);
              assertThat(((Number) failure.getArgs()[0]).longValue()).isEqualTo(9_000L);
              assertThat(((Number) failure.getArgs()[1]).longValue()).isEqualTo(8_388_608L);
            });

    OperationEntity operation = onlyOperation();
    assertThat(operation.getStatus()).isEqualTo(OperationStatus.FAILED);
    assertThat(operation.getResult()).contains("kailash.agent.response_too_large");
    verify(jsonRpcServer).sendResultAck(AGENT_A, operation.getId());
  }

  @Test
  void nonRpcInvokeFailureFallsBackToOperationTimeout() {
    when(jsonRpcServer.invoke(anyString(), anyString(), any(), any(Duration.class), any()))
        .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("boom")));

    assertThatThrownBy(
            () ->
                service.executeAndAwait(
                    "acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
        .isInstanceOf(ServiceUnavailableException.class)
        .satisfies(
            exception ->
                assertThat(((BaseException) exception).getErrorCode())
                    .isEqualTo(AgentErrorCode.AGENT_OPERATION_TIMEOUT));
  }

  @Test
  void inboundResponseTooLargeStillAcksWhenJournalAlreadyConverged() {
    when(repository.complete(
            anyString(), any(), eq(OperationStatus.FAILED), anyString(), any(Instant.class)))
        .thenReturn(0);

    JsonRpcException oversizedResponse =
        rpcFailureWithSize(IjsonrpcErrorCode.RESPONSE_TOO_LARGE, 9_000L, 8_388_608L);
    when(jsonRpcServer.invoke(anyString(), anyString(), any(), any(Duration.class), any()))
        .thenReturn(CompletableFuture.failedFuture(oversizedResponse));

    assertThatThrownBy(
            () ->
                service.executeAndAwait(
                    "probe_logs", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
        .isInstanceOf(BadGatewayException.class);
    verify(jsonRpcServer).sendResultAck(eq(AGENT_A), anyString());
  }

  @Test
  void inboundRequestTooLargeMapsTo422AndDoesNotClaimExecution() {
    when(jsonRpcServer.invoke(anyString(), anyString(), any(), any(Duration.class), any()))
        .thenReturn(
            CompletableFuture.completedFuture(
                JsonRpcResponse.failure(1L, JsonRpcError.requestTooLarge(9_000, 8_388_608))));

    assertThatThrownBy(
            () ->
                service.executeAndAwait(
                    "acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
        .isInstanceOf(UnprocessableEntityException.class)
        .satisfies(
            exception -> {
              BaseException failure = (BaseException) exception;
              assertThat(failure.getErrorCode()).isEqualTo(AgentErrorCode.AGENT_MESSAGE_TOO_LARGE);
              assertThat(failure.getArgs()).contains(9_000, 8_388_608, "ACQUIRE");
            });
    assertThat(onlyOperation().getStatus()).isEqualTo(OperationStatus.FAILED);
  }

  @Test
  void oversizedAgentResponseBecomes502FailureAndIsAcknowledged() {
    when(jsonRpcServer.invoke(anyString(), anyString(), any(), any(Duration.class), any()))
        .thenReturn(
            CompletableFuture.completedFuture(
                JsonRpcResponse.failure(
                    1L,
                    new JsonRpcError(
                        JsonRpcError.RESPONSE_TOO_LARGE,
                        "response message too large: bytes=9000, limit=8388608",
                        Map.of("bytes", 9_000, "limit", 8_388_608)))));

    assertThatThrownBy(
            () ->
                service.executeAndAwait(
                    "probe_logs", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
        .isInstanceOf(BadGatewayException.class)
        .satisfies(
            exception -> {
              BaseException failure = (BaseException) exception;
              assertThat(failure.getErrorCode()).isEqualTo(AgentErrorCode.AGENT_RESPONSE_TOO_LARGE);
              assertThat(((Number) failure.getArgs()[0]).longValue()).isEqualTo(9_000L);
              assertThat(((Number) failure.getArgs()[1]).longValue()).isEqualTo(8_388_608L);

              assertThat(failure.getArgs()[2]).isEqualTo("PROBE_LOGS");
            });

    OperationEntity operation = onlyOperation();
    assertThat(operation.getStatus()).isEqualTo(OperationStatus.FAILED);
    assertThat(operation.getResult())
        .contains("kailash.agent.response_too_large")
        .contains("bytes=9000");
    verify(jsonRpcServer).sendResultAck(AGENT_A, operation.getId());
  }

  @Test
  void agentSizeErrorMessagesDistinguishRejectedRequestFromExecutedResponse() {
    ResourceBundle bundle = ResourceBundle.getBundle("i18n/kailash-messages", Locale.ENGLISH);
    Object[] args = {9_000, 8_388_608, "agent response"};
    String requestMessage =
        new MessageFormat(bundle.getString(AgentErrorCode.AGENT_MESSAGE_TOO_LARGE.messageKey()))
            .format(args);
    String responseMessage =
        new MessageFormat(bundle.getString(AgentErrorCode.AGENT_RESPONSE_TOO_LARGE.messageKey()))
            .format(args);

    assertThat(requestMessage).contains("request was not sent");
    assertThat(responseMessage)
        .contains("may have executed")
        .doesNotContain("request was not sent");

    ResourceBundle chinese =
        ResourceBundle.getBundle("i18n/kailash-messages", Locale.SIMPLIFIED_CHINESE);
    String chineseRequest =
        new MessageFormat(chinese.getString(AgentErrorCode.AGENT_MESSAGE_TOO_LARGE.messageKey()))
            .format(args);
    String chineseResponse =
        new MessageFormat(chinese.getString(AgentErrorCode.AGENT_RESPONSE_TOO_LARGE.messageKey()))
            .format(args);
    assertThat(chineseRequest).contains("请求没有发出");
    assertThat(chineseResponse).contains("已经发出并可能已执行").doesNotContain("请求没有发出");
  }

  @Test
  void inflightDisconnectMarksDisconnected() {
    when(jsonRpcServer.invoke(anyString(), anyString(), any(), any(Duration.class), any()))
        .thenReturn(rpcFailure(IjsonrpcErrorCode.CONNECTION_FAILED));

    assertThatThrownBy(
            () ->
                service.executeAndAwait(
                    "acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
        .isInstanceOf(ServiceUnavailableException.class)
        .satisfies(
            exception ->
                assertThat(((ServiceUnavailableException) exception).getErrorCode())
                    .isEqualTo(AgentErrorCode.DISCONNECTED))
        .hasMessageContaining("disconnected in-flight");

    OperationEntity operation = onlyOperation();
    assertThat(operation.getStatus()).isEqualTo(OperationStatus.DISCONNECTED);
    assertThat(operation.getFinishedAt()).isNull();
    verify(jsonRpcServer, never()).sendResultAck(anyString(), anyString());
  }

  @Test
  void inflightDisconnectAppliedFalseLeavesRowSent() {
    when(jsonRpcServer.invoke(anyString(), anyString(), any(), any(Duration.class), any()))
        .thenReturn(rpcFailure(IjsonrpcErrorCode.CONNECTION_FAILED));
    when(repository.updateStatus(
            anyString(),
            eq(List.of(OperationStatus.SENT)),
            eq(OperationStatus.DISCONNECTED),
            any()))
        .thenReturn(0);

    assertThatThrownBy(
            () ->
                service.executeAndAwait(
                    "acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
        .isInstanceOf(ServiceUnavailableException.class)
        .hasMessageContaining("disconnected in-flight");

    assertThat(onlyOperation().getStatus())
        .as("翻 DISCONNECTED 落败——行保持 SENT（日志记 applied=false），归对账收敛")
        .isEqualTo(OperationStatus.SENT);
  }

  @Test
  void invokeTimeoutMarksCancelled() {
    when(jsonRpcServer.invoke(anyString(), anyString(), any(), any(Duration.class), any()))
        .thenReturn(rpcFailure(IjsonrpcErrorCode.INVOKE_TIMEOUT));

    assertThatThrownBy(
            () ->
                service.executeAndAwait(
                    "acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
        .isInstanceOf(ServiceUnavailableException.class)
        .satisfies(
            exception ->
                assertThat(((ServiceUnavailableException) exception).getErrorCode())
                    .isEqualTo(AgentErrorCode.AGENT_OPERATION_TIMEOUT));

    OperationEntity operation = onlyOperation();
    assertThat(operation.getStatus()).isEqualTo(OperationStatus.CANCELLED);
    assertThat(operation.getFinishedAt()).isNotNull();
    verify(metrics)
        .recordAgentOperation(
            eq("ACQUIRE"), eq("dispatch"), eq("success"), elapsedPhaseMillis(), eq("none"));
    verify(metrics)
        .recordAgentOperation(
            eq("ACQUIRE"), eq("result"), eq("timeout"), elapsedPhaseMillis(), eq("none"));
  }

  @Test
  void interruptedWaitCancelsAndThrows() throws Exception {
    CompletableFuture<Thread> waiterReady = new CompletableFuture<>();
    CompletableFuture<Void> allowInterrupterExit = new CompletableFuture<>();
    when(jsonRpcServer.invoke(anyString(), anyString(), any(), any(Duration.class), any()))
        .thenAnswer(
            invocation -> {
              waiterReady.complete(Thread.currentThread());
              return new CompletableFuture<JsonRpcResponse>();
            });
    Future<?> interrupter =
        executor.submit(
            () -> {
              waiterReady.orTimeout(5, TimeUnit.SECONDS).join().interrupt();
              allowInterrupterExit.join();
            });

    assertThatThrownBy(
            () ->
                service.executeAndAwait(
                    "acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
        .isInstanceOf(ServiceUnavailableException.class)
        .hasCauseInstanceOf(InterruptedException.class);

    assertThat(Thread.interrupted()).as("service restores the interrupt flag").isTrue();
    allowInterrupterExit.complete(null);
    assertThat(onlyOperation().getStatus()).isEqualTo(OperationStatus.CANCELLED);
    assertDoesNotThrow(() -> interrupter.get(1, TimeUnit.SECONDS));

    verify(metrics)
        .recordAgentOperation(
            eq("ACQUIRE"), eq("dispatch"), eq("success"), elapsedPhaseMillis(), eq("none"));
    verify(metrics)
        .recordAgentOperation(
            eq("ACQUIRE"), eq("result"), eq("timeout"), elapsedPhaseMillis(), eq("none"));
  }

  @Test
  void parseRejectsNullAndUnknownOperation() {
    assertThatThrownBy(
            () -> service.executeAndAwait(null, SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("unknown agent operation: null");
    assertThatThrownBy(
            () -> service.executeAndAwait("warp", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("unknown agent operation: warp");
  }

  @Test
  void waitTimeoutCancelsAndThrowsOperationTimeout() {
    Duration operationTimeout = Duration.ofMillis(200);
    properties.setOperationTimeout(operationTimeout);

    assertThatThrownBy(
            () ->
                service.executeAndAwait(
                    "acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
        .isInstanceOf(ServiceUnavailableException.class)
        .hasMessageContaining("did not finish before timeout")
        .hasCauseInstanceOf(TimeoutException.class);

    assertThat(onlyOperation().getStatus()).isEqualTo(OperationStatus.CANCELLED);
    verify(metrics)
        .recordAgentOperation(
            eq("ACQUIRE"), eq("dispatch"), eq("success"), elapsedPhaseMillis(), eq("none"));

    verify(metrics)
        .recordAgentOperation(
            eq("ACQUIRE"),
            eq("result"),
            eq("timeout"),
            elapsedPhaseMillisAtLeast(operationTimeout.toMillis()),
            eq("none"));
  }

  @Test
  void executeAndAwaitParsesSnapshotRefInAcquirePayload() {
    when(jsonRpcServer.invoke(anyString(), anyString(), any(), any(Duration.class), any()))
        .thenReturn(successResponse("{\"resourceName\":\"kg-snap\"}"));

    String result =
        service.executeAndAwait("acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload("snap-ref"));

    assertThat(result).isEqualTo("{\"resourceName\":\"kg-snap\"}");
    assertThat(onlyOperation().getStatus()).isEqualTo(OperationStatus.SUCCEEDED);
  }

  @Test
  void responseAfterExternalCancelRecordsLateResultAndCompensates() throws Exception {
    AtomicReference<CompletableFuture<JsonRpcResponse>> pending = new AtomicReference<>();
    when(jsonRpcServer.invoke(anyString(), anyString(), any(), any(Duration.class), any()))
        .thenAnswer(
            invocation -> {
              pending.set(new CompletableFuture<>());
              return pending.get();
            });
    Future<?> waiter =
        executor.submit(
            () ->
                service.executeAndAwait(
                    "acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)));

    String operationId = awaitFirstOperationId();
    repository.updateStatus(
        operationId, List.of(OperationStatus.SENT), OperationStatus.CANCELLED, Instant.now());
    pending
        .get()
        .complete(
            JsonRpcResponse.success(1, JSON.readTree(acquireResult("kg-late", "slot-user-1"))));

    assertThatThrownBy(() -> waiter.get(5, TimeUnit.SECONDS))
        .isInstanceOf(ExecutionException.class)
        .hasCauseInstanceOf(ServiceUnavailableException.class)
        .satisfies(
            exception ->
                assertThat(((ServiceUnavailableException) exception.getCause()).getErrorCode())
                    .isEqualTo(AgentErrorCode.AGENT_OPERATION_TIMEOUT))
        .satisfies(
            exception -> assertThat(exception.getCause().getCause()).as("结果迟到无 cause").isNull());

    OperationEntity operation = operations.get(operationId);
    assertThat(operation.getStatus()).isEqualTo(OperationStatus.CANCELLED);
    assertThat(operation.getResult()).isEqualTo(acquireResult("kg-late", "slot-user-1"));

    OperationEntity compensation = onlyDeprovision();
    assertThat(compensation.getStatus()).isEqualTo(OperationStatus.SENT);
    verify(jsonRpcServer).sendResultAck(AGENT_A, operationId);
  }

  @Test
  void failureResponseAfterExternalFinalizeKeepsFirstOutcome() throws Exception {
    AtomicReference<CompletableFuture<JsonRpcResponse>> pending = new AtomicReference<>();
    when(jsonRpcServer.invoke(anyString(), anyString(), any(), any(Duration.class), any()))
        .thenAnswer(
            invocation -> {
              pending.set(new CompletableFuture<>());
              return pending.get();
            });
    Future<?> waiter =
        executor.submit(
            () ->
                service.executeAndAwait(
                    "acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)));

    String operationId = awaitFirstOperationId();
    long invokeDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
    while (pending.get() == null && System.nanoTime() < invokeDeadline) {
      Thread.sleep(10);
    }
    assertThat(pending.get()).as("agent invoke reached before response race injection").isNotNull();
    repository.updateStatus(
        operationId, List.of(OperationStatus.SENT), OperationStatus.SUCCEEDED, Instant.now());
    pending
        .get()
        .complete(
            JsonRpcResponse.failure(
                1L,
                new JsonRpcError(
                    -32000,
                    "peer error",
                    JSON.readTree(
                        "{\"httpStatus\":404,\"messageKey\":\"kailash.slot.not_found\","
                            + "\"message\":\"slot missing\"}"))));

    assertThatThrownBy(() -> waiter.get(5, TimeUnit.SECONDS))
        .isInstanceOf(ExecutionException.class)
        .hasCauseInstanceOf(NotFoundException.class);

    OperationEntity operation = operations.get(operationId);
    assertThat(operation.getStatus()).isEqualTo(OperationStatus.SUCCEEDED);
    assertThat(operation.getResult()).as("首个终态的 result 不被覆写").isNull();
    verify(jsonRpcServer).sendResultAck(AGENT_A, operationId);
  }

  @Test
  void failedRecoveryResponseAfterExternalCancelCompensates() throws Exception {
    AtomicReference<CompletableFuture<JsonRpcResponse>> pending = new AtomicReference<>();
    when(jsonRpcServer.invoke(anyString(), anyString(), any(), any(Duration.class), any()))
        .thenAnswer(
            invocation -> {
              pending.set(new CompletableFuture<>());
              return pending.get();
            });
    Future<?> waiter =
        executor.submit(
            () ->
                service.executeAndAwait(
                    "acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)));

    String operationId = awaitFirstOperationId();
    repository.updateStatus(
        operationId, List.of(OperationStatus.SENT), OperationStatus.CANCELLED, Instant.now());
    pending
        .get()
        .complete(
            JsonRpcResponse.failure(
                1L,
                new JsonRpcError(
                    -32000,
                    "peer error",
                    JSON.readTree(
                        """
                        {"httpStatus":500,"messageKey":"java.lang.IllegalStateException",
                         "message":"acquire result serialization failed",
                         "acquireRecovery":{"resourceName":"kg-cancelled-recovery",
                           "credentials":{"username":"real-user","password":"real-pass","token":null}}}
                        """))));

    assertThatThrownBy(() -> waiter.get(5, TimeUnit.SECONDS))
        .isInstanceOf(ExecutionException.class)
        .hasCauseInstanceOf(ServiceUnavailableException.class);

    OperationEntity compensation = onlyDeprovision();
    JsonNode payload = JSON.readTree(compensation.getPayload());
    assertThat(payload.get("resourceName").asString()).isEqualTo("kg-cancelled-recovery");
    assertThat(payload.get("slotUsername").asString()).isEqualTo("real-user");
  }

  @Test
  void failureResponseWithMalformedErrorDataFailsFast() {
    when(jsonRpcServer.invoke(anyString(), anyString(), any(), any(Duration.class), any()))
        .thenReturn(
            CompletableFuture.completedFuture(
                JsonRpcResponse.failure(
                    1L,
                    new JsonRpcError(
                        -32000,
                        "peer error",
                        JSON.readTree(
                            "{\"httpStatus\":\"fast\",\"messageKey\":\"kailash.slot.not_found\"}")))));
    assertThatThrownBy(
            () ->
                service.executeAndAwait(
                    "acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("httpStatus must be a number");

    when(jsonRpcServer.invoke(anyString(), anyString(), any(), any(Duration.class), any()))
        .thenReturn(
            CompletableFuture.completedFuture(
                JsonRpcResponse.failure(
                    1L,
                    new JsonRpcError(
                        -32000, "peer error", JSON.readTree("{\"httpStatus\":404}")))));
    assertThatThrownBy(
            () ->
                service.executeAndAwait(
                    "acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("missing messageKey");
  }

  @Test
  void failureResponseWithoutMessageMapsNullDetail() {
    when(jsonRpcServer.invoke(anyString(), anyString(), any(), any(Duration.class), any()))
        .thenReturn(
            CompletableFuture.completedFuture(
                JsonRpcResponse.failure(
                    1L,
                    new JsonRpcError(
                        -32000,
                        "peer error",
                        JSON.readTree(
                            "{\"httpStatus\":404,\"messageKey\":\"kailash.slot.not_found\"}")))));

    assertThatThrownBy(
            () ->
                service.executeAndAwait(
                    "acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
        .isInstanceOf(NotFoundException.class);

    OperationEntity operation = onlyOperation();
    assertThat(operation.getStatus()).isEqualTo(OperationStatus.FAILED);
    verify(jsonRpcServer).sendResultAck(AGENT_A, operation.getId());
  }

  @ParameterizedTest(name = "[{index}] {0} {1}")
  @MethodSource("remoteFailureFidelityTable")
  void remoteFailurePreservesHttpStatusAndMessageKey(
      int httpStatus,
      String messageKey,
      Class<? extends BaseException> expectedType,
      ErrorCode expectedCode) {
    when(jsonRpcServer.invoke(anyString(), anyString(), any(), any(Duration.class), any()))
        .thenReturn(failureResponse(httpStatus, messageKey, "remote boom"));

    assertThatThrownBy(
            () ->
                service.executeAndAwait(
                    "acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
        .isInstanceOf(expectedType)
        .hasMessage("remote boom")
        .satisfies(
            exception ->
                assertThat(((BaseException) exception).getErrorCode()).isEqualTo(expectedCode));
  }

  static List<Arguments> remoteFailureFidelityTable() {
    return List.of(
        Arguments.of(
            400,
            "kailash.invalid_argument",
            BadRequestException.class,
            KailashErrorCode.INVALID_ARGUMENT),
        Arguments.of(
            404, "kailash.slot.not_found", NotFoundException.class, SlotErrorCode.SLOT_NOT_FOUND),
        Arguments.of(
            409,
            "kailash.slot.state_conflict",
            ConflictException.class,
            SlotErrorCode.SLOT_STATE_CONFLICT),
        Arguments.of(
            410,
            "kailash.slot.ttl_expired",
            BusinessException.class,
            SlotErrorCode.SLOT_TTL_EXPIRED),
        Arguments.of(
            500,
            "kailash.slot.restore_failed",
            InternalErrorException.class,
            SlotErrorCode.RESTORE_FAILED),
        Arguments.of(
            503,
            "kailash.slot.no_available_instance",
            ServiceUnavailableException.class,
            SlotErrorCode.NO_AVAILABLE_INSTANCE),
        Arguments.of(
            403, "kailash.auth.forbidden", ForbiddenException.class, AuthErrorCode.FORBIDDEN),
        Arguments.of(
            500,
            "sys.config_error",
            InternalErrorException.class,
            SystemErrorCode.CONFIGURATION_ERROR),
        Arguments.of(
            422,
            "kailash.unprocessable_entity",
            UnprocessableEntityException.class,
            KailashErrorCode.UNPROCESSABLE_ENTITY),
        Arguments.of(
            429, "kailash.rate_limited", RateLimitException.class, KailashErrorCode.RATE_LIMITED),
        Arguments.of(
            502, "kailash.bad_gateway", BadGatewayException.class, KailashErrorCode.BAD_GATEWAY),
        Arguments.of(
            504,
            "kailash.gateway_timeout",
            GatewayTimeoutException.class,
            KailashErrorCode.GATEWAY_TIMEOUT));
  }

  @Test
  void remoteFailureWithUnknownMessageKeyKeepsStatusAndPrefixesKey() {
    when(jsonRpcServer.invoke(anyString(), anyString(), any(), any(Duration.class), any()))
        .thenReturn(failureResponse(500, "java.lang.IllegalStateException", "driver bug"));

    assertThatThrownBy(
            () ->
                service.executeAndAwait(
                    "acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
        .isInstanceOf(InternalErrorException.class)
        .hasMessage("[java.lang.IllegalStateException] driver bug")
        .satisfies(
            exception ->
                assertThat(((InternalErrorException) exception).getErrorCode())
                    .isEqualTo(SystemErrorCode.INTERNAL_ERROR));
  }

  @Test
  void remoteUnsupportedOperationPassthroughPrecedesStatusRebuild() {
    when(jsonRpcServer.invoke(anyString(), anyString(), any(), any(Duration.class), any()))
        .thenReturn(
            failureResponse(
                500,
                "java.lang.UnsupportedOperationException",
                "probeLogs not supported by design"));

    assertThatThrownBy(
            () ->
                service.executeAndAwait(
                    "acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessage("probeLogs not supported by design");
  }

  @ParameterizedTest(name = "[{index}] unknown key at {0}")
  @MethodSource("remoteFailureUnknownKeyFallbackTable")
  void remoteFailureWithUnknownMessageKeyFallsBackPerStatus(
      int httpStatus, Class<? extends BaseException> expectedType, ErrorCode expectedCode) {
    when(jsonRpcServer.invoke(anyString(), anyString(), any(), any(Duration.class), any()))
        .thenReturn(failureResponse(httpStatus, "java.lang.IllegalStateException", "driver bug"));

    assertThatThrownBy(
            () ->
                service.executeAndAwait(
                    "acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
        .isInstanceOf(expectedType)
        .hasMessage("[java.lang.IllegalStateException] driver bug")
        .satisfies(
            exception ->
                assertThat(((BaseException) exception).getErrorCode()).isEqualTo(expectedCode));
  }

  static List<Arguments> remoteFailureUnknownKeyFallbackTable() {
    return List.of(
        Arguments.of(400, BadRequestException.class, KailashErrorCode.INVALID_ARGUMENT),
        Arguments.of(401, UnauthorizedException.class, AuthErrorCode.UNAUTHENTICATED),
        Arguments.of(403, ForbiddenException.class, AuthErrorCode.FORBIDDEN),
        Arguments.of(404, NotFoundException.class, SystemErrorCode.RESOURCE_NOT_FOUND),
        Arguments.of(409, ConflictException.class, SystemErrorCode.CONCURRENT_MODIFICATION),
        Arguments.of(410, BusinessException.class, SlotErrorCode.SLOT_TTL_EXPIRED),
        Arguments.of(
            422, UnprocessableEntityException.class, KailashErrorCode.UNPROCESSABLE_ENTITY),
        Arguments.of(429, RateLimitException.class, KailashErrorCode.RATE_LIMITED),
        Arguments.of(502, BadGatewayException.class, KailashErrorCode.BAD_GATEWAY),
        Arguments.of(504, GatewayTimeoutException.class, KailashErrorCode.GATEWAY_TIMEOUT));
  }

  @Test
  void remoteFailureRestoresBadGatewayWithArgsFromWire() {
    BaseException embedded =
        new BadGatewayException(KailashErrorCode.BAD_GATEWAY, new Object[] {"upstream-agent-1"});
    when(jsonRpcServer.invoke(anyString(), anyString(), any(), any(Duration.class), any()))
        .thenReturn(
            failureResponse(
                502,
                "kailash.bad_gateway",
                embedded.getMessage(),
                new Object[] {"upstream-agent-1"}));

    assertThatThrownBy(
            () ->
                service.executeAndAwait(
                    "acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
        .isInstanceOf(BadGatewayException.class)
        .satisfies(
            exception -> {
              BaseException remote = (BaseException) exception;
              assertThat(remote.getHttpStatus()).isEqualTo(502);
              assertThat(remote.getErrorCode()).isEqualTo(KailashErrorCode.BAD_GATEWAY);
              assertThat(remote.getMessage()).isEqualTo(embedded.getMessage());
              assertThat(remote.getArgs()).containsExactly("upstream-agent-1");
              MessageFormat template = new MessageFormat("bad gateway: {0}");
              assertThat(template.format(remote.getArgs()))
                  .isEqualTo(template.format(embedded.getArgs()))
                  .isEqualTo("bad gateway: upstream-agent-1");
            });
  }

  @Test
  void remoteFailureWithUnknownStatusFallsBackToServiceUnavailable() {
    when(jsonRpcServer.invoke(anyString(), anyString(), any(), any(Duration.class), any()))
        .thenReturn(failureResponse(418, "java.lang.IllegalStateException", "teapot"));

    assertThatThrownBy(
            () ->
                service.executeAndAwait(
                    "acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
        .isInstanceOf(ServiceUnavailableException.class)
        .hasMessage("[java.lang.IllegalStateException] teapot")
        .satisfies(
            exception ->
                assertThat(((BaseException) exception).getErrorCode())
                    .isEqualTo(KailashErrorCode.SERVICE_UNAVAILABLE));
  }

  @Test
  void remoteFailureWithUnknownMessageKeyAndNullMessageKeepsBareKey() {
    when(jsonRpcServer.invoke(anyString(), anyString(), any(), any(Duration.class), any()))
        .thenReturn(
            CompletableFuture.completedFuture(
                JsonRpcResponse.failure(
                    1L,
                    new JsonRpcError(
                        -32000,
                        "peer error",
                        JSON.readTree(
                            "{\"httpStatus\":500,\"messageKey\":\"java.lang.NullPointerException\"}")))));

    assertThatThrownBy(
            () ->
                service.executeAndAwait(
                    "acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
        .isInstanceOf(InternalErrorException.class)
        .hasMessage("[java.lang.NullPointerException]")
        .satisfies(
            exception ->
                assertThat(((BaseException) exception).getErrorCode())
                    .isEqualTo(SystemErrorCode.INTERNAL_ERROR));
  }

  @Test
  void remoteFailureRestoresParameterizedArgsFromWire() {

    BaseException embedded =
        new BadRequestException(KailashErrorCode.INVALID_ARGUMENT, new Object[] {"chrome"});
    when(jsonRpcServer.invoke(anyString(), anyString(), any(), any(Duration.class), any()))
        .thenReturn(
            failureResponse(
                400, "kailash.invalid_argument", embedded.getMessage(), new Object[] {"chrome"}));

    assertThatThrownBy(
            () ->
                service.executeAndAwait(
                    "acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
        .isInstanceOf(BadRequestException.class)
        .satisfies(
            exception -> {
              BaseException remote = (BaseException) exception;

              assertThat(remote.getHttpStatus()).isEqualTo(embedded.getHttpStatus());
              assertThat(remote.getErrorCode()).isEqualTo(embedded.getErrorCode());
              assertThat(remote.getErrorCode().messageKey())
                  .isEqualTo(embedded.getErrorCode().messageKey());
              assertThat(remote.getMessage()).isEqualTo(embedded.getMessage());
              assertThat(remote.getArgs()).containsExactly("chrome");

              MessageFormat template = new MessageFormat("invalid argument: {0}");
              assertThat(template.format(remote.getArgs()))
                  .isEqualTo(template.format(embedded.getArgs()))
                  .isEqualTo("invalid argument: chrome");
            });
  }

  @Test
  void remoteFailureWithoutArgsFieldKeepsLegacyNullArgs() {
    when(jsonRpcServer.invoke(anyString(), anyString(), any(), any(Duration.class), any()))
        .thenReturn(failureResponse(400, "kailash.invalid_argument", "slot name rejected"));

    assertThatThrownBy(
            () ->
                service.executeAndAwait(
                    "acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
        .isInstanceOf(BadRequestException.class)
        .hasMessage("slot name rejected")
        .satisfies(
            exception ->
                assertThat(((BaseException) exception).getArgs())
                    .as("无 args 字段的旧报文重建出 null args")
                    .isNull());
  }

  @Test
  void remoteFailureRestoresAcquireRecoveryFromWire() {
    ObjectNode error = JSON.createObjectNode();
    error.put("httpStatus", 500);
    error.put("messageKey", "java.lang.IllegalStateException");
    error.put("message", "acquire result serialization failed");
    ObjectNode recovery = error.putObject("acquireRecovery");
    recovery.put("resourceName", "real-resource");
    recovery.set(
        "credentials", JSON.valueToTree(new SlotCredentials("real-user", "real-pass", null)));
    when(jsonRpcServer.invoke(anyString(), anyString(), any(), any(Duration.class), any()))
        .thenReturn(
            CompletableFuture.completedFuture(
                JsonRpcResponse.failure(1L, new JsonRpcError(-32000, "peer error", error))));

    assertThatThrownBy(
            () ->
                service.executeAndAwait(
                    "acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
        .isInstanceOf(InternalErrorException.class)
        .satisfies(
            exception -> {
              AcquireRecoveryException marker =
                  Arrays.stream(exception.getSuppressed())
                      .filter(AcquireRecoveryException.class::isInstance)
                      .map(AcquireRecoveryException.class::cast)
                      .findFirst()
                      .orElseThrow();
              assertThat(marker.acquireResult().resourceName()).isEqualTo("real-resource");
              assertThat(marker.acquireResult().credentials().username()).isEqualTo("real-user");
            });
  }

  @Test
  void remoteUnsupportedOperationWithoutMessageUsesContractFallback() {
    ObjectNode error = JSON.createObjectNode();
    error.put("httpStatus", 500);
    error.put("messageKey", UnsupportedOperationException.class.getName());
    when(jsonRpcServer.invoke(anyString(), anyString(), any(), any(Duration.class), any()))
        .thenReturn(
            CompletableFuture.completedFuture(
                JsonRpcResponse.failure(1L, new JsonRpcError(-32000, "peer error", error))));

    assertThatThrownBy(
            () ->
                service.executeAndAwait(
                    "acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessage("agent operation unsupported (driver contract)");
  }

  @Test
  void lateResponseTooLargeUsesSame502MappingAsWaitingPath() {
    OperationEntity operation =
        saveOperation(OperationType.PROBE_LOGS, AGENT_A, OperationStatus.CANCELLED);
    JsonRpcResponse response =
        JsonRpcResponse.failure(1L, JsonRpcError.responseTooLarge(9_000, 8_388_608));

    service.recordLateResult(AGENT_A, operation.getId(), response);

    assertThat(operation.getStatus()).isEqualTo(OperationStatus.CANCELLED);
    assertThat(operation.getResult())
        .contains("kailash.agent.response_too_large")
        .contains("\"httpStatus\":502")
        .contains("\"args\":[9000,8388608,\"PROBE_LOGS\"]");
    verify(jsonRpcServer).sendResultAck(AGENT_A, operation.getId());
  }

  @Test
  void lateOversizedResponseForUnknownRowUsesUnknownTargetAndDoesNotAck() {
    JsonRpcResponse response =
        JsonRpcResponse.failure(1L, JsonRpcError.responseTooLarge(9_000, 8_388_608));

    assertThatCode(() -> service.recordLateResult(AGENT_A, "op-missing", response))
        .doesNotThrowAnyException();

    assertThat(operations).isEmpty();
    verify(jsonRpcServer, never()).sendResultAck(anyString(), anyString());
  }

  @Test
  void lateResultKeepsCancelledStateAndAcks() {
    OperationEntity operation =
        saveOperation(OperationType.PROVISION, AGENT_A, OperationStatus.CANCELLED);
    Instant finishedAt = operation.getFinishedAt();

    service.recordLateResult(AGENT_A, operation.getId(), true, "{\"done\":true}");

    assertThat(operation.getStatus()).isEqualTo(OperationStatus.CANCELLED);
    assertThat(operation.getResult()).isEqualTo("{\"done\":true}");
    assertThat(operation.getFinishedAt()).isEqualTo(finishedAt);

    InOrder writeBeforeAck = inOrder(repository, jsonRpcServer);
    writeBeforeAck.verify(repository).recordCancelledResult(operation.getId(), "{\"done\":true}");
    writeBeforeAck.verify(jsonRpcServer).sendResultAck(AGENT_A, operation.getId());

    assertThat(operations).hasSize(1);
    verify(jsonRpcServer, never()).invoke(eq(AGENT_A), eq("slot.deprovision"), any(), any(), any());
  }

  @Test
  void lateResultOnSentRowConvergesToCancelledAndAcks() {
    OperationEntity sent = saveOperation(OperationType.PROVISION, AGENT_A, OperationStatus.SENT);
    OperationEntity succeeded =
        saveOperation(OperationType.PROVISION, AGENT_A, OperationStatus.SUCCEEDED);

    service.recordLateResult(AGENT_A, sent.getId(), true, "{\"done\":true}");
    service.recordLateResult(AGENT_A, succeeded.getId(), true, "{\"done\":true}");

    assertThat(sent.getStatus())
        .as("SENT 行的迟到结果应经条件更新收敛 CANCELLED（与调用方 markCancelled 双写幂等）")
        .isEqualTo(OperationStatus.CANCELLED);
    assertThat(sent.getResult()).isEqualTo("{\"done\":true}");
    assertThat(sent.getFinishedAt()).isNotNull();
    assertThat(succeeded.getStatus()).isEqualTo(OperationStatus.SUCCEEDED);
    assertThat(succeeded.getResult()).isNull();
    verify(jsonRpcServer, times(1)).sendResultAck(AGENT_A, sent.getId());
    verify(jsonRpcServer, times(1)).sendResultAck(AGENT_A, succeeded.getId());
  }

  @Test
  void lateResultOnDisconnectedRowLeavesStateAlone() {
    OperationEntity displaced =
        saveOperation(OperationType.PROVISION, AGENT_A, OperationStatus.DISCONNECTED);

    service.recordLateResult(AGENT_A, displaced.getId(), true, "{\"done\":true}");

    assertThat(displaced.getStatus()).isEqualTo(OperationStatus.DISCONNECTED);
    assertThat(displaced.getResult()).isNull();
    verify(jsonRpcServer, never()).sendResultAck(anyString(), anyString());
  }

  @Test
  void lateResultConvergenceLostRaceLeavesRowUnresolved() {
    OperationEntity sent = saveOperation(OperationType.PROVISION, AGENT_A, OperationStatus.SENT);
    when(repository.updateStatus(
            eq(sent.getId()), any(), eq(OperationStatus.CANCELLED), any(Instant.class)))
        .thenReturn(0);

    service.recordLateResult(AGENT_A, sent.getId(), true, "{\"done\":true}");

    assertThat(sent.getStatus()).isEqualTo(OperationStatus.SENT);
    assertThat(sent.getResult()).isNull();
    verify(jsonRpcServer, never()).sendResultAck(anyString(), anyString());
  }

  @Test
  void lateResultRowVanishedDuringConvergenceWarnsOnly() {
    OperationEntity sent = saveOperation(OperationType.PROVISION, AGENT_A, OperationStatus.SENT);
    when(repository.findById(sent.getId()))
        .thenReturn(Optional.of(sent))
        .thenReturn(Optional.empty());

    assertDoesNotThrow(
        () -> service.recordLateResult(AGENT_A, sent.getId(), true, "{\"done\":true}"));

    verify(jsonRpcServer, never()).sendResultAck(anyString(), anyString());
  }

  @Test
  void lateResultOnMissingRowIsSilentlyIgnored() {
    assertDoesNotThrow(() -> service.recordLateResult(AGENT_A, "op-gone", true, "{\"done\":true}"));
    verify(jsonRpcServer, never()).sendResultAck(anyString(), anyString());
  }

  @Test
  void lateResultFromForeignAgentIsIgnored() {
    OperationEntity operation =
        saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.CANCELLED);
    operation.setPayload(acquirePayload(null));

    service.recordLateResult(
        AGENT_B, operation.getId(), true, acquireResult("kg-acquire", "slot-user-1"));

    assertThat(operation.getStatus()).isEqualTo(OperationStatus.CANCELLED);
    assertThat(operation.getResult()).isNull();
    assertThat(operations).hasSize(1);
    verify(jsonRpcServer, never()).sendResultAck(anyString(), anyString());
    verify(jsonRpcServer, never()).invoke(eq(AGENT_A), eq("slot.deprovision"), any(), any(), any());
  }

  @Test
  void pooledAcquireLateSuccessViaAgentResultsDoesNotCompensate() {
    OperationEntity operation = saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.SENT);
    operation.setPayload(pooledAcquirePayload());
    String result = acquireResult("kp_next", "kp_role");

    service.applyAgentResults(
        AGENT_A,
        List.of(new AgentMessages.OpReport(operation.getId(), "completed", "SUCCEEDED", result)));

    assertThat(operation.getStatus()).isEqualTo(OperationStatus.SUCCEEDED);
    assertThat(operation.getResult()).isEqualTo(result);
    assertNoDeprovisionSaved();
  }

  @Test
  void pooledAcquireResponseAfterJournalCancelledDoesNotCompensate() throws Exception {
    AtomicReference<CompletableFuture<JsonRpcResponse>> pending = new AtomicReference<>();
    when(jsonRpcServer.invoke(anyString(), anyString(), any(), any(Duration.class), any()))
        .thenAnswer(
            invocation -> {
              pending.set(new CompletableFuture<>());
              return pending.get();
            });
    Future<?> waiter =
        executor.submit(
            () ->
                service.executeAndAwait(
                    "acquire", "pool-cancelled", AGENT_A, INSTANCE, pooledAcquirePayload()));
    String operationId = awaitFirstOperationId();
    repository.updateStatus(
        operationId, List.of(OperationStatus.SENT), OperationStatus.CANCELLED, Instant.now());
    pending
        .get()
        .complete(JsonRpcResponse.success(1, JSON.readTree(acquireResult("kp_next", "kp_role"))));

    assertThatThrownBy(() -> waiter.get(5, TimeUnit.SECONDS))
        .isInstanceOf(ExecutionException.class)
        .hasCauseInstanceOf(ServiceUnavailableException.class);
    assertThat(operations.get(operationId).getStatus()).isEqualTo(OperationStatus.CANCELLED);
    assertNoDeprovisionSaved();
  }

  @Test
  void pooledAcquireSuccessFromReconnectReconcileDoesNotCompensate() {
    OperationEntity operation =
        saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.DISCONNECTED);
    operation.setPayload(pooledAcquirePayload());

    service.reconcileOps(
        AGENT_A,
        List.of(
            new AgentMessages.OpReport(
                operation.getId(), "completed", "SUCCEEDED", acquireResult("kp_next", "kp_role"))));

    assertThat(operation.getStatus()).isEqualTo(OperationStatus.SUCCEEDED);
    assertNoDeprovisionSaved();
  }

  private void assertNoDeprovisionSaved() {
    verify(repository, never())
        .save(argThat(candidate -> candidate.getOp() == OperationType.DEPROVISION));
    verify(jsonRpcServer, never())
        .invoke(eq(AGENT_A), eq("slot.deprovision"), any(), any(Duration.class), any());
  }

  @Test
  void lateAcquireSuccessTriggersCompensation() {
    OperationEntity operation =
        saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.CANCELLED);
    operation.setPayload(acquirePayload("snapshot-ref"));
    String lateResult = acquireResult("kg-acquire", "slot-user-1");

    service.recordLateResult(AGENT_A, operation.getId(), true, lateResult);

    service.recordLateResult(AGENT_A, operation.getId(), true, lateResult);

    assertThat(operation.getStatus()).isEqualTo(OperationStatus.CANCELLED);
    assertThat(operation.getResult()).isEqualTo(lateResult);
    List<OperationEntity> compensations = deprovisions();
    assertThat(compensations).hasSize(1);
    OperationEntity compensation = compensations.getFirst();
    assertThat(compensation.getAgentId()).isEqualTo(AGENT_A);
    assertThat(compensation.getInstanceName()).isEqualTo(INSTANCE);
    assertThat(compensation.getSlotId()).isEqualTo(SLOT_ID);
    assertThat(compensation.getStatus()).isEqualTo(OperationStatus.SENT);
    JsonNode payload = JSON.readTree(compensation.getPayload());
    assertThat(payload.get("category").asString()).isEqualTo("postgresql");
    assertThat(payload.get("spec")).isEqualTo(JSON.readTree(operation.getPayload()).get("spec"));
    assertThat(payload.get("resourceName").asString()).isEqualTo("kg-acquire");
    assertThat(payload.get("slotUsername").asString()).isEqualTo("slot-user-1");
    assertThat(payload.get("compensation").asBoolean()).isTrue();
    assertThat(payload.has("snapshotRef")).isFalse();
    assertThat(payload.has("credentials")).isFalse();
    assertThat(payload.get("spec").has("credentials")).isFalse();

    verify(jsonRpcServer, times(1))
        .invoke(eq(AGENT_A), eq("slot.deprovision"), any(), any(Duration.class), any());
    verify(jsonRpcServer, times(2)).sendResultAck(AGENT_A, operation.getId());
  }

  @Test
  void compensationCopiesCredentialGroupIdAndKeepsOriginalSlotId() {
    OperationEntity operation =
        saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.CANCELLED);
    operation.setPayload(
        "{\"category\":\"postgresql\",\"spec\":{\"category\":\"postgresql\"},"
            + "\"credentialGroupId\":91}");

    service.recordLateResult(
        AGENT_A, operation.getId(), true, acquireResult("kg-acquire-group", "slot-user-1"));

    OperationEntity compensation = onlyDeprovision();
    JsonNode payload = JSON.readTree(compensation.getPayload());
    assertThat(payload.get("credentialGroupId").asLong()).isEqualTo(91L);
    assertThat(compensation.getSlotId()).isEqualTo(operation.getSlotId());
  }

  @Test
  void lateAcquireWithoutSlotUsernameStillCompensates() {
    OperationEntity operation =
        saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.CANCELLED);
    operation.setPayload(acquirePayload(null));

    service.recordLateResult(AGENT_A, operation.getId(), true, "{\"resourceName\":\"kg-nouser\"}");

    OperationEntity compensation = onlyDeprovision();
    JsonNode payload = JSON.readTree(compensation.getPayload());
    assertThat(payload.get("resourceName").asString()).isEqualTo("kg-nouser");
    assertThat(payload.get("slotUsername").isNull()).isTrue();
    assertThat(payload.get("compensation").asBoolean()).isTrue();
    verify(jsonRpcServer)
        .invoke(eq(AGENT_A), eq("slot.deprovision"), any(), any(Duration.class), any());
  }

  @Test
  void compensationCarriesTenantIdFromAcquirePayload() {
    OperationEntity operation =
        saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.CANCELLED);
    operation.setPayload(acquirePayload(null, "\"tenant-a\""));

    service.recordLateResult(
        AGENT_A, operation.getId(), true, acquireResult("kg-acquire", "slot-user-1"));

    JsonNode payload = JSON.readTree(onlyDeprovision().getPayload());
    assertThat(payload.get("tenantId").asString()).isEqualTo("tenant-a");
  }

  @Test
  void compensationKeepsExplicitNullTenantIdKey() {
    OperationEntity operation =
        saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.CANCELLED);
    operation.setPayload(acquirePayload(null, "null"));

    service.recordLateResult(
        AGENT_A, operation.getId(), true, acquireResult("kg-acquire", "slot-user-1"));

    JsonNode payload = JSON.readTree(onlyDeprovision().getPayload());
    assertThat(payload.has("tenantId")).as("tenantId key must be preserved, not dropped").isTrue();
    assertThat(payload.get("tenantId").isNull()).isTrue();
  }

  @Test
  void compensationPutsNullTenantIdKeyWhenAcquirePayloadOmitsIt() {
    OperationEntity operation =
        saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.CANCELLED);
    operation.setPayload(acquirePayload(null));

    service.recordLateResult(
        AGENT_A, operation.getId(), true, acquireResult("kg-acquire", "slot-user-1"));

    JsonNode payload = JSON.readTree(onlyDeprovision().getPayload());
    assertThat(payload.has("tenantId")).as("tenantId key must be preserved, not dropped").isTrue();
    assertThat(payload.get("tenantId").isNull()).isTrue();
  }

  @Test
  void compensationSurvivesNonStringTenantIdNode() {
    OperationEntity operation =
        saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.CANCELLED);
    operation.setPayload(acquirePayload(null, "{\"bogus\":1}"));

    service.recordLateResult(
        AGENT_A, operation.getId(), true, acquireResult("kg-acquire", "slot-user-1"));

    JsonNode payload = JSON.readTree(onlyDeprovision().getPayload());
    assertThat(payload.has("tenantId")).isTrue();
    assertThat(payload.get("tenantId").isNull()).isTrue();
  }

  @Test
  void noCompensationForLateProvisionWithoutAllocatingSlot() {
    OperationEntity operation =
        saveOperation(OperationType.PROVISION, AGENT_A, OperationStatus.CANCELLED);

    service.recordLateResult(
        AGENT_A, operation.getId(), true, acquireResult("kg-provision", "slot-user-1"));

    assertThat(operations).hasSize(1);
    assertThat(operation.getStatus()).isEqualTo(OperationStatus.CANCELLED);
    verify(slotRepository).findById(SLOT_ID);
    verify(jsonRpcServer, never()).invoke(eq(AGENT_A), eq("slot.deprovision"), any(), any(), any());
  }

  @Test
  void lateAcquirePhaseProvisionSuccessTriggersCompensation() {
    OperationEntity operation =
        saveOperation(OperationType.PROVISION, AGENT_A, OperationStatus.CANCELLED);
    when(slotRepository.findById(SLOT_ID)).thenReturn(Optional.of(allocatingSlot()));

    service.recordLateResult(AGENT_A, operation.getId(), true, "{}");
    service.recordLateResult(AGENT_A, operation.getId(), true, "{}");

    OperationEntity compensation = onlyDeprovision();
    JsonNode payload = JSON.readTree(compensation.getPayload());
    assertThat(payload.get("category").asString()).isEqualTo("engine-test");
    assertThat(payload.get("spec").get("resourceName").asString()).isEqualTo("kg-spec");
    assertThat(payload.get("credentialGroupId").asLong()).isEqualTo(91L);
    assertThat(payload.get("tenantId").asString()).isEqualTo("tenant-a");
    assertThat(payload.get("resourceName").asString()).isEqualTo("kg-real");
    assertThat(payload.get("slotUsername").asString()).isEqualTo("slot-user");
    assertThat(payload.get("compensation").asBoolean()).isTrue();
    assertThat(payload.has("credentials")).isFalse();
    verify(jsonRpcServer, times(1))
        .invoke(eq(AGENT_A), eq("slot.deprovision"), any(), any(Duration.class), any());
  }

  @Test
  void lateAcquirePhaseProvisionSuccessWithoutCredentialsOrGroupStillCompensates() {
    OperationEntity operation =
        saveOperation(OperationType.PROVISION, AGENT_A, OperationStatus.CANCELLED);
    SlotEntity slot = allocatingSlot();
    slot.setCredentials(null);
    slot.setCredentialGroupId(null);
    when(slotRepository.findById(SLOT_ID)).thenReturn(Optional.of(slot));

    service.recordLateResult(AGENT_A, operation.getId(), true, "{}");

    JsonNode payload = JSON.readTree(onlyDeprovision().getPayload());
    assertThat(payload.get("resourceName").asString()).isEqualTo("kg-real");
    assertThat(payload.get("slotUsername").isNull()).isTrue();
    assertThat(payload.get("credentialGroupId").isNull()).isTrue();
  }

  @Test
  void lateAcquirePhaseProvisionSuccessDoesNotDuplicateActiveDeprovision() {
    OperationEntity operation =
        saveOperation(OperationType.PROVISION, AGENT_A, OperationStatus.CANCELLED);
    when(slotRepository.findById(SLOT_ID)).thenReturn(Optional.of(allocatingSlot()));
    saveDeprovision("kg-real", OperationStatus.SENT);

    service.recordLateResult(AGENT_A, operation.getId(), true, "{}");

    assertThat(deprovisions()).hasSize(1);
    verify(jsonRpcServer, never())
        .invoke(eq(AGENT_A), eq("slot.deprovision"), any(), any(Duration.class), any());
  }

  @Test
  void lateProvisionSuccessForTerminalSlotDoesNotCompensate() {
    OperationEntity operation =
        saveOperation(OperationType.PROVISION, AGENT_A, OperationStatus.CANCELLED);
    SlotEntity slot = allocatingSlot();
    slot.setStatus(SlotStatus.ALLOCATED);
    when(slotRepository.findById(SLOT_ID)).thenReturn(Optional.of(slot));

    service.recordLateResult(AGENT_A, operation.getId(), true, "{}");

    assertThat(operations).hasSize(1);
    verify(jsonRpcServer, never()).invoke(eq(AGENT_A), eq("slot.deprovision"), any(), any(), any());
  }

  @Test
  void noCompensationForFailedLateAcquire() {
    OperationEntity operation =
        saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.CANCELLED);
    operation.setPayload(acquirePayload(null));

    service.recordLateResult(AGENT_A, operation.getId(), false, "{\"error\":{\"httpStatus\":500}}");

    assertThat(operations).hasSize(1);
    assertThat(operation.getResult()).isEqualTo("{\"error\":{\"httpStatus\":500}}");
    verify(jsonRpcServer, never()).invoke(eq(AGENT_A), eq("slot.deprovision"), any(), any(), any());
  }

  @Test
  void lateAcquireCleanupFailureWithRecoveryTriggersCompensation() {
    OperationEntity operation =
        saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.CANCELLED);
    operation.setPayload(acquirePayload(null));
    String failedResult =
        """
        {"httpStatus":500,"messageKey":"java.lang.IllegalStateException",
         "message":"acquire result serialization failed",
         "acquireRecovery":{"resourceName":"kg-recovery",
           "credentials":{"username":"real-user","password":"real-pass","token":null}}}
        """;

    service.recordLateResult(AGENT_A, operation.getId(), false, failedResult);
    service.recordLateResult(AGENT_A, operation.getId(), false, failedResult);

    assertThat(deprovisions()).hasSize(1);
    OperationEntity compensation = onlyDeprovision();
    JsonNode payload = JSON.readTree(compensation.getPayload());
    assertThat(payload.get("resourceName").asString()).isEqualTo("kg-recovery");
    assertThat(payload.get("slotUsername").asString()).isEqualTo("real-user");
    assertThat(payload.get("compensation").asBoolean()).isTrue();
    verify(jsonRpcServer)
        .invoke(eq(AGENT_A), eq("slot.deprovision"), any(), any(Duration.class), any());
  }

  @Test
  void compensationSkippedWhenActiveDeprovisionExists() {
    OperationEntity cancelledAcquire =
        saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.CANCELLED);
    cancelledAcquire.setPayload(acquirePayload(null));
    saveDeprovision("kg-acquire", OperationStatus.SENT);

    service.recordLateResult(
        AGENT_A, cancelledAcquire.getId(), true, acquireResult("kg-acquire", "slot-user-1"));

    assertThat(deprovisions()).hasSize(1);
    verify(jsonRpcServer, never()).invoke(eq(AGENT_A), eq("slot.deprovision"), any(), any(), any());
  }

  @Test
  void compensationCreatedWhenPreviousDeprovisionCancelled() {
    OperationEntity cancelledAcquire =
        saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.CANCELLED);
    cancelledAcquire.setPayload(acquirePayload(null));
    saveDeprovision("kg-acquire", OperationStatus.CANCELLED);

    service.recordLateResult(
        AGENT_A, cancelledAcquire.getId(), true, acquireResult("kg-acquire", "slot-user-1"));

    List<OperationEntity> compensations = deprovisions();
    assertThat(compensations)
        .filteredOn(candidate -> candidate.getStatus() == OperationStatus.SENT)
        .hasSize(1);
    verify(jsonRpcServer)
        .invoke(eq(AGENT_A), eq("slot.deprovision"), any(), any(Duration.class), any());
  }

  @Test
  void compensationForDifferentResourceNameNotBlocked() {
    OperationEntity cancelledAcquire =
        saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.CANCELLED);
    cancelledAcquire.setPayload(acquirePayload(null));
    saveDeprovision("kg-other", OperationStatus.SENT);

    service.recordLateResult(
        AGENT_A, cancelledAcquire.getId(), true, acquireResult("kg-acquire", "slot-user-1"));

    assertThat(
            deprovisions().stream()
                .filter(
                    candidate ->
                        "kg-acquire"
                            .equals(
                                JSON.readTree(candidate.getPayload())
                                    .path("resourceName")
                                    .asString(null)))
                .count())
        .isEqualTo(1);
  }

  @Test
  void compensationDispatchSuccessFinalizesQuietly() {
    OperationEntity operation =
        saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.CANCELLED);
    operation.setPayload(acquirePayload(null));
    when(jsonRpcServer.invoke(
            eq(AGENT_A), eq("slot.deprovision"), any(), any(Duration.class), any()))
        .thenReturn(successResponse("{}"));

    service.recordLateResult(
        AGENT_A, operation.getId(), true, acquireResult("kg-acquire", "slot-user-1"));

    OperationEntity compensation = onlyDeprovision();
    assertThat(compensation.getStatus()).isEqualTo(OperationStatus.SUCCEEDED);
    assertThat(compensation.getResult()).isEqualTo("{}");
    assertThat(compensation.getFinishedAt()).isNotNull();
    verify(jsonRpcServer).sendResultAck(AGENT_A, compensation.getId());

    verify(auditService, never())
        .record(
            any(
                AuditEventRecord
                    .class));

  }

  @Test
  void compensationDispatchFailureConvergesToCancelledWithAudit() {
    OperationEntity operation =
        saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.CANCELLED);
    operation.setPayload(acquirePayload(null));
    when(jsonRpcServer.invoke(
            eq(AGENT_A), eq("slot.deprovision"), any(), any(Duration.class), any()))
        .thenReturn(failureResponse(500, "kailash.slot.deprovision_failed", "deprovision boom"));

    service.recordLateResult(
        AGENT_A, operation.getId(), true, acquireResult("kg-acquire", "slot-user-1"));

    OperationEntity compensation = onlyDeprovision();
    assertThat(compensation.getStatus()).isEqualTo(OperationStatus.CANCELLED);
    assertThat(compensation.getFinishedAt()).isNotNull();
    assertThat(compensation.getResult()).contains("deprovision boom");
    ArgumentCaptor<AuditEventRecord> captor = ArgumentCaptor.forClass(AuditEventRecord.class);
    verify(auditService).record(captor.capture());
    AuditEventRecord record = captor.getValue();
    assertThat(record.eventType()).isEqualTo(AuditEventType.AGENT_COMPENSATION_FAILED);
    assertThat(record.outcome()).isEqualTo(AuditEventRecord.OUTCOME_FAILURE);
    assertThat(record.slotId()).isEqualTo(SLOT_ID);
    assertThat(record.triggerSource()).isEqualTo(TriggerSource.API);
  }

  @Test
  void compensationDispatchTimeoutCancelsAndAudits() {
    OperationEntity operation =
        saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.CANCELLED);
    operation.setPayload(acquirePayload(null));
    when(jsonRpcServer.invoke(
            eq(AGENT_A), eq("slot.deprovision"), any(), any(Duration.class), any()))
        .thenReturn(rpcFailure(IjsonrpcErrorCode.INVOKE_TIMEOUT));

    service.recordLateResult(
        AGENT_A, operation.getId(), true, acquireResult("kg-acquire", "slot-user-1"));

    OperationEntity compensation = onlyDeprovision();
    assertThat(compensation.getStatus()).isEqualTo(OperationStatus.CANCELLED);
    assertThat(compensation.getFinishedAt()).isNotNull();
    verify(auditService).record(any(AuditEventRecord.class));
  }

  @Test
  void compensationDispatchMessageTooLargeCancelsWithOversizeReason() {
    OperationEntity operation =
        saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.CANCELLED);
    operation.setPayload(acquirePayload(null));
    when(jsonRpcServer.invoke(
            eq(AGENT_A), eq("slot.deprovision"), any(), any(Duration.class), any()))
        .thenReturn(rpcFailure(IjsonrpcErrorCode.MESSAGE_TOO_LARGE));

    service.recordLateResult(
        AGENT_A, operation.getId(), true, acquireResult("kg-ar-msglarge", "slot-user-1"));

    OperationEntity compensation = onlyDeprovision();
    assertThat(compensation.getStatus()).isEqualTo(OperationStatus.CANCELLED);
    assertThat(compensation.getFinishedAt()).isNotNull();
    ArgumentCaptor<AuditEventRecord> captor = ArgumentCaptor.forClass(AuditEventRecord.class);
    verify(auditService).record(captor.capture());
    assertThat(captor.getValue().eventType()).isEqualTo(AuditEventType.AGENT_COMPENSATION_FAILED);
    assertThat(captor.getValue().failureReason()).isEqualTo("AGENT_DISPATCH_MESSAGE_TOO_LARGE");

    verify(jsonRpcServer, never())
        .sendResultAck(
            eq(AGENT_A),
            eq(
                compensation
                    .getId()));

  }

  @Test
  void compensationDispatchResponseTooLargeCancelsWithOversizeReason() {
    OperationEntity operation =
        saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.CANCELLED);
    operation.setPayload(acquirePayload(null));
    when(jsonRpcServer.invoke(
            eq(AGENT_A), eq("slot.deprovision"), any(), any(Duration.class), any()))
        .thenReturn(rpcFailure(IjsonrpcErrorCode.RESPONSE_TOO_LARGE));

    service.recordLateResult(
        AGENT_A, operation.getId(), true, acquireResult("kg-ar-resplarge", "slot-user-1"));

    OperationEntity compensation = onlyDeprovision();
    assertThat(compensation.getStatus()).isEqualTo(OperationStatus.CANCELLED);
    ArgumentCaptor<AuditEventRecord> captor = ArgumentCaptor.forClass(AuditEventRecord.class);
    verify(auditService).record(captor.capture());
    assertThat(captor.getValue().failureReason()).isEqualTo("AGENT_DISPATCH_RESPONSE_TOO_LARGE");

    verify(jsonRpcServer).sendResultAck(AGENT_A, compensation.getId());
  }

  @Test
  void compensationDispatchNoConnectionMarksDisconnected() {
    OperationEntity operation =
        saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.CANCELLED);
    operation.setPayload(acquirePayload(null));
    when(jsonRpcServer.invoke(
            eq(AGENT_A), eq("slot.deprovision"), any(), any(Duration.class), any()))
        .thenReturn(rpcFailure(IjsonrpcErrorCode.NO_CONNECTION));

    service.recordLateResult(
        AGENT_A, operation.getId(), true, acquireResult("kg-acquire", "slot-user-1"));

    OperationEntity compensation = onlyDeprovision();
    assertThat(compensation.getStatus()).isEqualTo(OperationStatus.DISCONNECTED);
    assertThat(compensation.getFinishedAt()).isNull();

    verify(auditService, never())
        .record(
            any(
                AuditEventRecord
                    .class));

  }

  @Test
  void compensationDispatchDisconnectedAppliedFalseLeavesRowSent() {
    OperationEntity operation =
        saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.CANCELLED);
    operation.setPayload(acquirePayload(null));
    when(jsonRpcServer.invoke(
            eq(AGENT_A), eq("slot.deprovision"), any(), any(Duration.class), any()))
        .thenReturn(rpcFailure(IjsonrpcErrorCode.NO_CONNECTION));
    when(repository.updateStatus(
            anyString(),
            eq(List.of(OperationStatus.SENT)),
            eq(OperationStatus.DISCONNECTED),
            any()))
        .thenReturn(0);

    service.recordLateResult(
        AGENT_A, operation.getId(), true, acquireResult("kg-ar-disc", "slot-user-1"));

    OperationEntity compensation = onlyDeprovision();
    assertThat(compensation.getStatus())
        .as("翻 DISCONNECTED 落败（返回 0）——行保持 SENT，日志记 applied=false")
        .isEqualTo(OperationStatus.SENT);

    verify(auditService, never())
        .record(
            any(
                AuditEventRecord
                    .class));

  }

  @Test
  void compensationDispatchTimeoutAppliedFalseSkipsAudit() {
    OperationEntity operation =
        saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.CANCELLED);
    operation.setPayload(acquirePayload(null));
    when(jsonRpcServer.invoke(
            eq(AGENT_A), eq("slot.deprovision"), any(), any(Duration.class), any()))
        .thenReturn(rpcFailure(IjsonrpcErrorCode.INVOKE_TIMEOUT));
    when(repository.updateStatus(
            anyString(), any(), eq(OperationStatus.CANCELLED), any(Instant.class)))
        .thenReturn(0);

    service.recordLateResult(
        AGENT_A, operation.getId(), true, acquireResult("kg-ar-timeout", "slot-user-1"));

    OperationEntity compensation = onlyDeprovision();
    assertThat(compensation.getStatus())
        .as("翻 CANCELLED 落败——行保持 SENT，日志记 applied=false")
        .isEqualTo(OperationStatus.SENT);

    verify(auditService, never())
        .record(
            any(
                AuditEventRecord
                    .class));

  }

  @Test
  void compensationResponseAfterExternalCancelIsCaughtAndLogged() {
    OperationEntity operation =
        saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.CANCELLED);
    operation.setPayload(acquirePayload(null));
    when(jsonRpcServer.invoke(
            eq(AGENT_A), eq("slot.deprovision"), any(), any(Duration.class), any()))
        .thenAnswer(
            invocation -> {

              operations.values().stream()
                  .filter(
                      candidate ->
                          candidate.getOp() == OperationType.DEPROVISION
                              && candidate.getStatus() == OperationStatus.SENT)
                  .forEach(
                      candidate -> {
                        candidate.setStatus(OperationStatus.CANCELLED);
                        candidate.setFinishedAt(Instant.now());
                      });
              return successResponse("{}");
            });

    assertDoesNotThrow(
        () ->
            service.recordLateResult(
                AGENT_A, operation.getId(), true, acquireResult("kg-ar-ext", "slot-user-1")));

    OperationEntity compensation = onlyDeprovision();
    assertThat(compensation.getStatus()).isEqualTo(OperationStatus.CANCELLED);
    assertThat(compensation.getResult()).as("CANCELLED 竞态腿仍条件补记 result").isEqualTo("{}");
    verify(jsonRpcServer).sendResultAck(AGENT_A, compensation.getId());
  }

  @Test
  void reconcileNotReceivedCancelsUnresolvedRowsOnly() {
    OperationEntity sent = saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.SENT);
    OperationEntity displaced =
        saveOperation(OperationType.PROVISION, AGENT_A, OperationStatus.DISCONNECTED);
    OperationEntity terminal =
        saveOperation(OperationType.SNAPSHOT, AGENT_A, OperationStatus.SUCCEEDED);

    service.reconcileOps(
        AGENT_A,
        List.of(
            new AgentMessages.OpReport(sent.getId(), "notReceived", null, null),
            new AgentMessages.OpReport(displaced.getId(), "notReceived", null, null),
            new AgentMessages.OpReport(terminal.getId(), "notReceived", null, null)));

    assertThat(sent.getStatus()).isEqualTo(OperationStatus.CANCELLED);
    assertThat(sent.getFinishedAt()).isNotNull();
    assertThat(displaced.getStatus()).isEqualTo(OperationStatus.CANCELLED);

    assertThat(terminal.getStatus()).isEqualTo(OperationStatus.SUCCEEDED);
    assertThat(terminal.getFinishedAt()).isNotNull();
  }

  @Test
  void reconcileNotReceivedAbortDeprovisionRetriesAllocatingSlot() {
    OperationEntity operation =
        saveOperation(OperationType.DEPROVISION, AGENT_A, OperationStatus.DISCONNECTED);
    operation.setPayload(
        """
        {"category":"engine-test","spec":{"category":"engine-test","resourceName":"kg-spec"},
         "credentialGroupId":91,"tenantId":"tenant-a","resourceName":"kg-real",
         "slotUsername":"slot-user"}
        """);
    when(slotRepository.findById(SLOT_ID)).thenReturn(Optional.of(allocatingSlot()));

    service.reconcileOps(
        AGENT_A, List.of(new AgentMessages.OpReport(operation.getId(), "notReceived", null, null)));

    assertThat(operation.getStatus()).isEqualTo(OperationStatus.CANCELLED);
    List<OperationEntity> deprovisions = deprovisions();
    assertThat(deprovisions).hasSize(2);
    OperationEntity retry =
        deprovisions.stream()
            .filter(
                candidate -> JSON.readTree(candidate.getPayload()).path("compensation").asBoolean())
            .findFirst()
            .orElseThrow();
    JsonNode payload = JSON.readTree(retry.getPayload());
    assertThat(retry.getStatus()).isEqualTo(OperationStatus.SENT);
    assertThat(payload.get("compensation").asBoolean()).isTrue();
    assertThat(payload.get("resourceName").asString()).isEqualTo("kg-real");
    assertThat(payload.get("slotUsername").asString()).isEqualTo("slot-user");
    verify(jsonRpcServer, times(1))
        .invoke(eq(AGENT_A), eq("slot.deprovision"), any(), any(Duration.class), any());
  }

  @Test
  void reconcileNotReceivedAbortDeprovisionSkipsActiveCompensation() {
    OperationEntity operation =
        saveOperation(OperationType.DEPROVISION, AGENT_A, OperationStatus.DISCONNECTED);
    operation.setPayload(
        """
        {"category":"engine-test","spec":{"category":"engine-test","resourceName":"kg-spec"},
         "credentialGroupId":91,"tenantId":"tenant-a","resourceName":"kg-real",
         "slotUsername":"slot-user"}
        """);
    when(slotRepository.findById(SLOT_ID)).thenReturn(Optional.of(allocatingSlot()));
    saveDeprovision("kg-real", OperationStatus.SENT);

    service.reconcileOps(
        AGENT_A, List.of(new AgentMessages.OpReport(operation.getId(), "notReceived", null, null)));

    assertThat(operation.getStatus()).isEqualTo(OperationStatus.CANCELLED);
    assertThat(deprovisions()).hasSize(2);
    verify(jsonRpcServer, never())
        .invoke(eq(AGENT_A), eq("slot.deprovision"), any(), any(Duration.class), any());
  }

  @Test
  void reconcileNotReceivedAbortDeprovisionForTerminalSlotDoesNotRetry() {
    OperationEntity operation =
        saveOperation(OperationType.DEPROVISION, AGENT_A, OperationStatus.DISCONNECTED);
    operation.setPayload(
        """
        {"category":"engine-test","spec":{"category":"engine-test","resourceName":"kg-spec"},
         "credentialGroupId":91,"tenantId":"tenant-a","resourceName":"kg-real",
         "slotUsername":"slot-user"}
        """);
    SlotEntity slot = allocatingSlot();
    slot.setStatus(SlotStatus.ALLOCATED);
    when(slotRepository.findById(SLOT_ID)).thenReturn(Optional.of(slot));

    service.reconcileOps(
        AGENT_A, List.of(new AgentMessages.OpReport(operation.getId(), "notReceived", null, null)));

    assertThat(operation.getStatus()).isEqualTo(OperationStatus.CANCELLED);
    assertThat(operations).hasSize(1);
    verify(jsonRpcServer, never())
        .invoke(eq(AGENT_A), eq("slot.deprovision"), any(), any(Duration.class), any());
  }

  @Test
  void reconcileNotReceivedAbortDeprovisionRetriesWithoutSlotUsername() {
    OperationEntity operation =
        saveOperation(OperationType.DEPROVISION, AGENT_A, OperationStatus.DISCONNECTED);
    operation.setPayload(
        """
        {"category":"engine-test","spec":{"category":"engine-test","resourceName":"kg-spec"},
         "credentialGroupId":91,"tenantId":"tenant-a","resourceName":"kg-real"}
        """);
    when(slotRepository.findById(SLOT_ID)).thenReturn(Optional.of(allocatingSlot()));

    service.reconcileOps(
        AGENT_A, List.of(new AgentMessages.OpReport(operation.getId(), "notReceived", null, null)));

    OperationEntity retry =
        deprovisions().stream()
            .filter(
                candidate -> JSON.readTree(candidate.getPayload()).path("compensation").asBoolean())
            .findFirst()
            .orElseThrow();
    assertThat(JSON.readTree(retry.getPayload()).get("slotUsername").isNull()).isTrue();
  }

  @Test
  void reconcileInflightKeepsUnresolvedRow() {
    OperationEntity displaced =
        saveOperation(OperationType.PROVISION, AGENT_A, OperationStatus.DISCONNECTED);
    OperationEntity sent = saveOperation(OperationType.PROVISION, AGENT_A, OperationStatus.SENT);

    service.reconcileOps(
        AGENT_A,
        List.of(
            new AgentMessages.OpReport(displaced.getId(), "inflight", null, null),
            new AgentMessages.OpReport(sent.getId(), "inflight", null, null)));

    assertThat(displaced.getStatus()).isEqualTo(OperationStatus.DISCONNECTED);
    assertThat(displaced.getFinishedAt()).isNull();
    assertThat(sent.getStatus()).isEqualTo(OperationStatus.SENT);
    assertThat(sent.getFinishedAt()).isNull();

    verify(jsonRpcServer, never())
        .sendResultAck(
            anyString(),
            anyString());

  }

  @Test
  void reconcileLegacyIncompleteStateWarnsAndSkips() {
    OperationEntity displaced =
        saveOperation(OperationType.PROVISION, AGENT_A, OperationStatus.DISCONNECTED);

    service.reconcileOps(
        AGENT_A, List.of(new AgentMessages.OpReport(displaced.getId(), "incomplete", null, null)));

    assertThat(displaced.getStatus()).isEqualTo(OperationStatus.DISCONNECTED);
    assertThat(displaced.getFinishedAt()).isNull();

    verify(jsonRpcServer, never())
        .sendResultAck(
            anyString(),
            anyString());

  }

  @Test
  void reconcileCompletedSuccessFinalizesAndCompensatesOrphanAcquire() {
    OperationEntity displaced =
        saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.DISCONNECTED);
    displaced.setPayload(acquirePayload(null));

    service.reconcileOps(
        AGENT_A,
        List.of(
            new AgentMessages.OpReport(
                displaced.getId(),
                "completed",
                "SUCCEEDED",
                acquireResult("kg-acquire", "slot-user-1"))));

    assertThat(displaced.getStatus()).isEqualTo(OperationStatus.SUCCEEDED);
    assertThat(displaced.getResult()).isEqualTo(acquireResult("kg-acquire", "slot-user-1"));
    verify(jsonRpcServer).sendResultAck(AGENT_A, displaced.getId());

    OperationEntity compensation = onlyDeprovision();
    assertThat(compensation.getStatus()).isEqualTo(OperationStatus.SENT);
    verify(jsonRpcServer)
        .invoke(eq(AGENT_A), eq("slot.deprovision"), any(), any(Duration.class), any());
  }

  @Test
  void reconcileCompletedSuccessFinalizesWithoutCompensationForNonAcquire() {
    OperationEntity displaced =
        saveOperation(OperationType.PROVISION, AGENT_A, OperationStatus.DISCONNECTED);

    service.reconcileOps(
        AGENT_A,
        List.of(
            new AgentMessages.OpReport(
                displaced.getId(), "completed", "SUCCEEDED", "{\"done\":true}")));

    assertThat(displaced.getStatus()).isEqualTo(OperationStatus.SUCCEEDED);
    assertThat(operations).hasSize(1);
  }

  @Test
  void reconcileCompletedProvisionSuccessCompensatesAllocatingSlotOnlyOnce() {
    OperationEntity displaced =
        saveOperation(OperationType.PROVISION, AGENT_A, OperationStatus.DISCONNECTED);
    when(slotRepository.findById(SLOT_ID)).thenReturn(Optional.of(allocatingSlot()));
    AgentMessages.OpReport report =
        new AgentMessages.OpReport(displaced.getId(), "completed", "SUCCEEDED", "{}");

    service.reconcileOps(AGENT_A, List.of(report));
    service.reconcileOps(AGENT_A, List.of(report));

    assertThat(displaced.getStatus()).isEqualTo(OperationStatus.SUCCEEDED);
    assertThat(deprovisions()).hasSize(1);
    verify(jsonRpcServer, times(1))
        .invoke(eq(AGENT_A), eq("slot.deprovision"), any(), any(Duration.class), any());
  }

  @Test
  void reconcileCompletedFailureFinalizesFailedRow() {
    OperationEntity displaced =
        saveOperation(OperationType.PROVISION, AGENT_A, OperationStatus.DISCONNECTED);

    service.reconcileOps(
        AGENT_A,
        List.of(
            new AgentMessages.OpReport(
                displaced.getId(),
                "completed",
                "FAILED",
                "{\"error\":{\"httpStatus\":404,\"messageKey\":\"kailash.slot.not_found\","
                    + "\"message\":\"slot missing\"}}")));

    assertThat(displaced.getStatus()).isEqualTo(OperationStatus.FAILED);
    assertThat(displaced.getResult()).contains("slot missing");
    verify(jsonRpcServer).sendResultAck(AGENT_A, displaced.getId());
  }

  @Test
  void reconcileCompletedTwiceKeepsFirstOutcome() {
    OperationEntity displaced =
        saveOperation(OperationType.PROVISION, AGENT_A, OperationStatus.DISCONNECTED);

    service.reconcileOps(
        AGENT_A,
        List.of(
            new AgentMessages.OpReport(
                displaced.getId(), "completed", "SUCCEEDED", "{\"first\":1}")));
    service.reconcileOps(
        AGENT_A,
        List.of(
            new AgentMessages.OpReport(
                displaced.getId(), "completed", "FAILED", "{\"second\":2}")));

    assertThat(displaced.getStatus()).isEqualTo(OperationStatus.SUCCEEDED);
    assertThat(displaced.getResult()).isEqualTo("{\"first\":1}");
  }

  @Test
  void reconcileCompletedTwiceCompensatesOrphanAcquireOnlyOnce() {
    OperationEntity displaced =
        saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.DISCONNECTED);
    displaced.setPayload(acquirePayload(null));
    AgentMessages.OpReport report =
        new AgentMessages.OpReport(
            displaced.getId(),
            "completed",
            "SUCCEEDED",
            acquireResult("kg-acquire", "slot-user-1"));

    service.reconcileOps(AGENT_A, List.of(report));
    OperationEntity firstCompensation = onlyDeprovision();
    firstCompensation.setStatus(OperationStatus.CANCELLED);
    firstCompensation.setFinishedAt(Instant.now());

    service.reconcileOps(AGENT_A, List.of(report));

    assertThat(displaced.getStatus()).isEqualTo(OperationStatus.SUCCEEDED);
    assertThat(deprovisions()).hasSize(1);
    verify(jsonRpcServer, times(1))
        .invoke(eq(AGENT_A), eq("slot.deprovision"), any(), any(Duration.class), any());
  }

  @Test
  void reconcileUnknownStateWarnsAndSkips() {
    OperationEntity sent = saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.SENT);

    service.reconcileOps(
        AGENT_A, List.of(new AgentMessages.OpReport(sent.getId(), "warping", null, null)));

    assertThat(sent.getStatus()).isEqualTo(OperationStatus.SENT);
  }

  @Test
  void reconcileSkipsMissingAndForeignRows() {
    OperationEntity foreign = saveOperation(OperationType.ACQUIRE, AGENT_B, OperationStatus.SENT);

    assertDoesNotThrow(
        () ->
            service.reconcileOps(
                AGENT_A,
                List.of(
                    new AgentMessages.OpReport("op-gone", "notReceived", null, null),
                    new AgentMessages.OpReport(foreign.getId(), "notReceived", null, null))));

    assertThat(foreign.getStatus()).isEqualTo(OperationStatus.SENT);
  }

  @Test
  void applyAgentResultsFinalizesUnresolvedRowAndCompensates() {
    OperationEntity stranded = saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.SENT);
    stranded.setPayload(acquirePayload(null));

    service.applyAgentResults(
        AGENT_A,
        List.of(
            new AgentMessages.OpReport(
                stranded.getId(),
                "completed",
                "SUCCEEDED",
                acquireResult("kg-agent-results", "slot-user-1"))));

    assertThat(stranded.getStatus()).isEqualTo(OperationStatus.SUCCEEDED);
    assertThat(stranded.getResult()).isEqualTo(acquireResult("kg-agent-results", "slot-user-1"));
    verify(jsonRpcServer).sendResultAck(AGENT_A, stranded.getId());
    OperationEntity compensation = onlyDeprovision();
    assertThat(compensation.getStatus()).isEqualTo(OperationStatus.SENT);
    verify(jsonRpcServer)
        .invoke(eq(AGENT_A), eq("slot.deprovision"), any(), any(Duration.class), any());
  }

  @Test
  void applyAgentResultsReAcksTerminalRowIdempotently() {
    OperationEntity succeeded =
        saveOperation(OperationType.PROVISION, AGENT_A, OperationStatus.SUCCEEDED);
    succeeded.setResult("{\"first\":true}");

    service.applyAgentResults(
        AGENT_A,
        List.of(
            new AgentMessages.OpReport(
                succeeded.getId(), "completed", "SUCCEEDED", "{\"second\":false}")));

    assertThat(succeeded.getStatus()).isEqualTo(OperationStatus.SUCCEEDED);
    assertThat(succeeded.getResult()).as("首个终态的 result 不被补报覆写").isEqualTo("{\"first\":true}");
    verify(jsonRpcServer, times(1)).sendResultAck(AGENT_A, succeeded.getId());

    verify(repository, never()).recordCancelledResult(anyString(), any());
  }

  @Test
  void applyAgentResultsBackfillsCancelledRow() {
    OperationEntity cancelled =
        saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.CANCELLED);
    cancelled.setPayload(acquirePayload(null));

    service.applyAgentResults(
        AGENT_A,
        List.of(
            new AgentMessages.OpReport(
                cancelled.getId(),
                "completed",
                "SUCCEEDED",
                acquireResult("kg-backfill", "slot-user-1"))));

    assertThat(cancelled.getStatus()).isEqualTo(OperationStatus.CANCELLED);
    assertThat(cancelled.getResult()).isEqualTo(acquireResult("kg-backfill", "slot-user-1"));
    verify(jsonRpcServer).sendResultAck(AGENT_A, cancelled.getId());
    assertThat(onlyDeprovision().getStatus()).isEqualTo(OperationStatus.SENT);
  }

  @Test
  void applyAgentResultsIgnoresNonCompletedStates() {
    OperationEntity stranded = saveDeprovision("kg-ar-weird", OperationStatus.SENT);

    service.applyAgentResults(
        AGENT_A,
        List.of(
            new AgentMessages.OpReport(stranded.getId(), "inflight", null, null),
            new AgentMessages.OpReport(stranded.getId(), "notReceived", null, null)));

    assertThat(stranded.getStatus()).isEqualTo(OperationStatus.SENT);

    verify(jsonRpcServer, never())
        .sendResultAck(
            anyString(),
            anyString());

  }

  @Test
  void applyAgentResultsSkipsMissingAndForeignRows() {
    OperationEntity foreign = saveOperation(OperationType.ACQUIRE, AGENT_B, OperationStatus.SENT);

    assertDoesNotThrow(
        () ->
            service.applyAgentResults(
                AGENT_A,
                List.of(
                    new AgentMessages.OpReport(
                        "op-gone", "completed", "SUCCEEDED", "{\"done\":true}"),
                    new AgentMessages.OpReport(
                        foreign.getId(), "completed", "SUCCEEDED", "{\"done\":true}"))));

    assertThat(foreign.getStatus()).isEqualTo(OperationStatus.SENT);

    verify(jsonRpcServer, never())
        .sendResultAck(
            anyString(),
            anyString());

  }

  @Test
  void applyAgentResultsRecordsFailureWithoutThrowing() {
    OperationEntity stranded = saveDeprovision("kg-ar-fail", OperationStatus.SENT);

    assertDoesNotThrow(
        () ->
            service.applyAgentResults(
                AGENT_A,
                List.of(
                    new AgentMessages.OpReport(
                        stranded.getId(),
                        "completed",
                        "FAILED",
                        "{\"error\":{\"httpStatus\":500,\"messageKey\":\"kailash.internal_error\","
                            + "\"message\":\"boom\"}}"))));

    assertThat(stranded.getStatus()).isEqualTo(OperationStatus.FAILED);
    verify(jsonRpcServer).sendResultAck(AGENT_A, stranded.getId());
  }

  @Test
  void applyAgentResultsSkipsNullReportEntries() {
    OperationEntity stranded = saveDeprovision("kg-ar-null", OperationStatus.SENT);

    service.applyAgentResults(
        AGENT_A,
        Arrays.asList(
            null,
            new AgentMessages.OpReport(null, "completed", "SUCCEEDED", "{\"x\":1}"),
            new AgentMessages.OpReport(
                stranded.getId(), "completed", "SUCCEEDED", "{\"done\":true}")));

    assertThat(stranded.getStatus()).isEqualTo(OperationStatus.SUCCEEDED);
    verify(jsonRpcServer).sendResultAck(AGENT_A, stranded.getId());
  }

  @Test
  void applyAgentResultsOnFailedRowReAcksAndKeepsFirstOutcome() {
    OperationEntity failed =
        saveOperation(OperationType.PROVISION, AGENT_A, OperationStatus.FAILED);
    failed.setResult("{\"first-fail\":true}");

    service.applyAgentResults(
        AGENT_A,
        List.of(
            new AgentMessages.OpReport(failed.getId(), "completed", "SUCCEEDED", "{\"later\":1}")));

    assertThat(failed.getStatus()).isEqualTo(OperationStatus.FAILED);
    assertThat(failed.getResult()).as("首个终态的 result 不被补报覆写").isEqualTo("{\"first-fail\":true}");
    verify(jsonRpcServer).sendResultAck(AGENT_A, failed.getId());
  }

  @Test
  void applyAgentResultsCompletionLostRaceWithUnresolvedReloadWarns() {
    OperationEntity sent = saveDeprovision("kg-ar-race", OperationStatus.SENT);
    when(repository.complete(eq(sent.getId()), any(), any(), any(), any(Instant.class)))
        .thenReturn(0);

    assertDoesNotThrow(
        () ->
            service.applyAgentResults(
                AGENT_A,
                List.of(
                    new AgentMessages.OpReport(
                        sent.getId(), "completed", "SUCCEEDED", "{\"done\":true}"))));

    assertThat(sent.getStatus()).isEqualTo(OperationStatus.SENT);
    verify(jsonRpcServer, never()).sendResultAck(anyString(), anyString());
  }

  @Test
  void applyAgentResultsOperationVanishedDuringFinalizeWarns() {
    OperationEntity sent = saveDeprovision("kg-ar-vanish", OperationStatus.SENT);
    when(repository.complete(eq(sent.getId()), any(), any(), any(), any(Instant.class)))
        .thenReturn(0);
    when(repository.findById(sent.getId()))
        .thenReturn(Optional.of(sent))
        .thenReturn(Optional.empty());

    assertDoesNotThrow(
        () ->
            service.applyAgentResults(
                AGENT_A,
                List.of(
                    new AgentMessages.OpReport(
                        sent.getId(), "completed", "SUCCEEDED", "{\"done\":true}"))));

    verify(jsonRpcServer, never()).sendResultAck(anyString(), anyString());
  }

  @Test
  void flagStaleCompensationsCancelsStaleDisconnectedCompensation() {
    OperationEntity compensation =
        saveOperation(OperationType.DEPROVISION, AGENT_A, OperationStatus.DISCONNECTED);
    compensation.setPayload(compensationPayload("kg-acquire"));
    Instant now = Instant.parse("2026-01-02T00:00:00Z");

    int flagged = service.flagStaleCompensations(now);

    assertThat(flagged).isEqualTo(1);
    assertThat(compensation.getStatus()).isEqualTo(OperationStatus.CANCELLED);
    assertThat(compensation.getFinishedAt()).isEqualTo(now);
    ArgumentCaptor<AuditEventRecord> captor = ArgumentCaptor.forClass(AuditEventRecord.class);
    verify(auditService).record(captor.capture());
    AuditEventRecord record = captor.getValue();
    assertThat(record.eventType()).isEqualTo(AuditEventType.AGENT_COMPENSATION_FAILED);
    assertThat(record.triggerSource()).isEqualTo(TriggerSource.SWEEPER);
    assertThat(record.operator()).isEqualTo("system");
    JsonNode detail = JSON.readTree(record.detailJson());
    assertThat(detail.get("operationId").asString()).isEqualTo(compensation.getId());
    assertThat(detail.get("agentId").asString()).isEqualTo(AGENT_A);
  }

  @Test
  void flagStaleCompensationsSkipsPlainDeprovision() {
    OperationEntity deprovision =
        saveOperation(OperationType.DEPROVISION, AGENT_A, OperationStatus.DISCONNECTED);
    deprovision.setPayload(deprovisionPayload("kg-acquire", false));

    int flagged = service.flagStaleCompensations(Instant.parse("2026-01-02T00:00:00Z"));

    assertThat(flagged).isEqualTo(0);
    assertThat(deprovision.getStatus()).isEqualTo(OperationStatus.DISCONNECTED);

    verify(auditService, never())
        .record(
            any(
                AuditEventRecord
                    .class));

  }

  @Test
  void flagStaleCompensationsKeepsFreshCompensation() {
    OperationEntity compensation =
        saveOperation(OperationType.DEPROVISION, AGENT_A, OperationStatus.DISCONNECTED);
    compensation.setPayload(compensationPayload("kg-acquire"));
    compensation.setCreatedAt(Instant.parse("2026-01-01T23:59:58Z"));
    properties.setOperationTimeout(null);
    properties.getOperationTimeouts().put("deprovision", Duration.ofSeconds(10));
    newService();

    int flagged = service.flagStaleCompensations(Instant.parse("2026-01-02T00:00:00Z"));

    assertThat(flagged).isEqualTo(0);
    assertThat(compensation.getStatus()).isEqualTo(OperationStatus.DISCONNECTED);

    verify(auditService, never())
        .record(
            any(
                AuditEventRecord
                    .class));

  }

  @Test
  void flagStaleCompensationsSkipsAlreadyUpdatedRow() {
    OperationEntity compensation =
        saveOperation(OperationType.DEPROVISION, AGENT_A, OperationStatus.DISCONNECTED);
    compensation.setPayload(compensationPayload("kg-acquire"));
    when(repository.updateStatus(
            eq(compensation.getId()),
            eq(List.of(OperationStatus.DISCONNECTED)),
            eq(OperationStatus.CANCELLED),
            any(Instant.class)))
        .thenReturn(0);

    int flagged = service.flagStaleCompensations(Instant.parse("2026-01-02T00:00:00Z"));

    assertThat(flagged).isEqualTo(0);
    assertThat(compensation.getStatus()).isEqualTo(OperationStatus.DISCONNECTED);

    verify(auditService, never())
        .record(
            any(
                AuditEventRecord
                    .class));

  }

  @Test
  void alertStuckUnresolvedOperationsAlertsStaleRowWithoutFinalizing() {
    OperationEntity stale = saveOperation(OperationType.PROVISION, AGENT_A, OperationStatus.SENT);
    stale.setCreatedAt(Instant.parse("2026-01-01T00:00:00Z"));

    int alerted = service.alertStuckUnresolvedOperations(Instant.parse("2026-01-02T00:00:00Z"));

    assertThat(alerted).isEqualTo(1);
    assertThat(stale.getStatus()).as("N1 不自动定态——结果未知，收敛归对账/补报").isEqualTo(OperationStatus.SENT);
    assertThat(stale.getFinishedAt()).isNull();
    ArgumentCaptor<AuditEventRecord> captor = ArgumentCaptor.forClass(AuditEventRecord.class);
    verify(auditService).record(captor.capture());
    AuditEventRecord record = captor.getValue();
    assertThat(record.eventType()).isEqualTo(AuditEventType.AGENT_OPERATION_STUCK);
    assertThat(record.outcome()).isEqualTo(AuditEventRecord.OUTCOME_FAILURE);
    assertThat(record.resourceName())
        .as("按行去重锚 = operationId（与 AGENT_DOWN_ALERT 的 agentId 幕次锚同范式）")
        .isEqualTo(stale.getId());
    assertThat(record.operator()).isEqualTo("system");
    assertThat(record.triggerSource()).isEqualTo(TriggerSource.SWEEPER);
    assertThat(record.slotId()).isEqualTo(SLOT_ID);
    JsonNode detail = JSON.readTree(record.detailJson());
    assertThat(detail.get("operationId").asString()).isEqualTo(stale.getId());
    assertThat(detail.get("op").asString()).isEqualTo("PROVISION");
    assertThat(detail.get("age").asString()).isEqualTo("PT24H");
  }

  @Test
  void alertStuckUnresolvedOperationsAlertsEachRowOnlyOnce() {
    OperationEntity stale = saveOperation(OperationType.PROVISION, AGENT_A, OperationStatus.SENT);
    when(auditEventRepository.existsByEventTypeAndResourceNameAndOccurredAtAfter(
            eq(AuditEventType.AGENT_OPERATION_STUCK.name()), eq(stale.getId()), any()))
        .thenReturn(true);

    int alerted = service.alertStuckUnresolvedOperations(Instant.parse("2026-01-02T00:00:00Z"));

    assertThat(alerted).isZero();

    verify(auditService, never())
        .record(
            any(
                AuditEventRecord
                    .class));

  }

  @Test
  void alertStuckUnresolvedOperationsSkipsFreshRows() {
    OperationEntity fresh = saveOperation(OperationType.SNAPSHOT, AGENT_A, OperationStatus.SENT);
    fresh.setCreatedAt(Instant.parse("2026-01-02T00:00:00Z").minus(Duration.ofMinutes(30)));

    int alerted = service.alertStuckUnresolvedOperations(Instant.parse("2026-01-02T00:00:00Z"));

    assertThat(alerted).isZero();

    verify(auditService, never())
        .record(
            any(
                AuditEventRecord
                    .class));

  }

  @Test
  void alertStuckUnresolvedOperationsSkipsCompensations() {
    OperationEntity compensation =
        saveOperation(OperationType.DEPROVISION, AGENT_A, OperationStatus.DISCONNECTED);
    compensation.setPayload(compensationPayload("kg-stuck-comp"));

    int alerted = service.alertStuckUnresolvedOperations(Instant.parse("2026-01-02T00:00:00Z"));

    assertThat(alerted).isZero();
    assertThat(compensation.getStatus()).isEqualTo(OperationStatus.DISCONNECTED);

    verify(auditService, never())
        .record(
            any(
                AuditEventRecord
                    .class));

  }

  @Test
  void reconcileWithAgentAsksAgentAndConvergesUnresolvedRows() {
    OperationEntity stranded = saveDeprovision("kg-stuck", OperationStatus.SENT);
    when(repository.findByAgentIdAndStatusIn(eq(AGENT_A), any()))
        .thenAnswer(
            invocation ->
                operations.values().stream()
                    .filter(
                        candidate ->
                            AGENT_A.equals(candidate.getAgentId())
                                && (candidate.getStatus() == OperationStatus.SENT
                                    || candidate.getStatus() == OperationStatus.DISCONNECTED))
                    .toList());
    ArgumentCaptor<Object> params = ArgumentCaptor.forClass(Object.class);
    when(jsonRpcServer.invoke(
            eq(AGENT_A), eq("agent.reconcileOps"), params.capture(), eq(Duration.ofSeconds(30))))
        .thenReturn(
            CompletableFuture.completedFuture(
                JsonRpcResponse.success(
                    1, List.of(Map.of("operationId", stranded.getId(), "state", "notReceived")))));

    service.reconcileWithAgent(AGENT_A);

    assertThat(params.getValue())
        .as("对账 params 契约 = 裸 op id 数组（与 agent 侧 handler 的解析对齐）")
        .isEqualTo(List.of(stranded.getId()));
    verify(repository)
        .updateStatus(
            eq(stranded.getId()), any(), eq(OperationStatus.CANCELLED), any(Instant.class));
  }

  @Test
  void reconcileWithAgentSkipsInvokeWhenNoUnresolvedRows() {
    when(repository.findByAgentIdAndStatusIn(eq(AGENT_A), any())).thenReturn(List.of());

    service.reconcileWithAgent(AGENT_A);

    verify(jsonRpcServer, never())
        .invoke(eq(AGENT_A), eq("agent.reconcileOps"), any(), any(Duration.class));
  }

  @Test
  void reconcileWithAgentKeepsUnresolvedOnInvokeFailure() {
    saveDeprovision("kg-stuck-2", OperationStatus.SENT);
    when(repository.findByAgentIdAndStatusIn(eq(AGENT_A), any()))
        .thenAnswer(
            invocation ->
                operations.values().stream()
                    .filter(candidate -> candidate.getStatus() == OperationStatus.SENT)
                    .toList());
    when(jsonRpcServer.invoke(eq(AGENT_A), eq("agent.reconcileOps"), any(), any(Duration.class)))
        .thenReturn(rpcFailure(IjsonrpcErrorCode.NO_CONNECTION));

    service.reconcileWithAgent(AGENT_A);

    verify(repository, never())
        .updateStatus(
            anyString(),
            any(),
            any(),
            any());

  }

  @Test
  void reconcileWithAgentKeepsUnresolvedOnAgentRejection() {
    saveDeprovision("kg-stuck-3", OperationStatus.SENT);
    when(repository.findByAgentIdAndStatusIn(eq(AGENT_A), any()))
        .thenAnswer(
            invocation ->
                operations.values().stream()
                    .filter(candidate -> candidate.getStatus() == OperationStatus.SENT)
                    .toList());
    when(jsonRpcServer.invoke(eq(AGENT_A), eq("agent.reconcileOps"), any(), any(Duration.class)))
        .thenReturn(
            CompletableFuture.completedFuture(
                JsonRpcResponse.failure(1L, new JsonRpcError(-32601, "Method not found", null))));

    service.reconcileWithAgent(AGENT_A);

    verify(repository, never())
        .updateStatus(
            anyString(),
            any(),
            any(),
            any());

  }

  @Test
  void reconcileWithAgentToleratesMalformedReportPayload() {
    saveDeprovision("kg-stuck-4", OperationStatus.SENT);
    when(repository.findByAgentIdAndStatusIn(eq(AGENT_A), any()))
        .thenAnswer(
            invocation ->
                operations.values().stream()
                    .filter(candidate -> candidate.getStatus() == OperationStatus.SENT)
                    .toList());
    when(jsonRpcServer.invoke(eq(AGENT_A), eq("agent.reconcileOps"), any(), any(Duration.class)))
        .thenReturn(
            CompletableFuture.completedFuture(
                JsonRpcResponse.success(1, JSON.readTree("{\"unexpected\":\"shape\"}"))));

    service.reconcileWithAgent(AGENT_A);

    verify(repository, never())
        .updateStatus(
            anyString(),
            any(),
            any(),
            any());

  }

  @Test
  void reconcileWithAgentToleratesMalformedListReportPayload() {
    saveDeprovision("kg-stuck-4l", OperationStatus.SENT);
    when(repository.findByAgentIdAndStatusIn(eq(AGENT_A), any()))
        .thenAnswer(
            invocation ->
                operations.values().stream()
                    .filter(candidate -> candidate.getStatus() == OperationStatus.SENT)
                    .toList());
    when(jsonRpcServer.invoke(eq(AGENT_A), eq("agent.reconcileOps"), any(), any(Duration.class)))
        .thenReturn(
            CompletableFuture.completedFuture(
                JsonRpcResponse.success(
                    1, List.of(Map.of("operationId", "op-m-list-first", "outcome", List.of())))));

    service.reconcileWithAgent(AGENT_A);

    verify(repository, never())
        .updateStatus(
            anyString(),
            any(),
            any(),
            any());

  }

  @Test
  void malformedReportLogOmitsCredentialsAndCarriesFirstOperationId() {
    saveDeprovision("kg-m7", OperationStatus.SENT);
    when(repository.findByAgentIdAndStatusIn(eq(AGENT_A), any()))
        .thenAnswer(
            invocation ->
                operations.values().stream()
                    .filter(candidate -> candidate.getStatus() == OperationStatus.SENT)
                    .toList());

    when(jsonRpcServer.invoke(eq(AGENT_A), eq("agent.reconcileOps"), any(), any(Duration.class)))
        .thenReturn(
            CompletableFuture.completedFuture(
                JsonRpcResponse.success(
                    1,
                    JSON.readTree(
                        "[{\"operationId\":\"op-m7-first\",\"outcome\":[],\"result\":"
                            + "\"{\\\"credentials\\\":{\\\"password\\\":\\\"probe-password-42\\\"}}\"}]"))));
    Logger logger = (Logger) LoggerFactory.getLogger(AgentOperationService.class);
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    logger.addAppender(appender);
    try {
      service.reconcileWithAgent(AGENT_A);
    } finally {
      logger.detachAppender(appender);
    }

    String logged =
        appender.list.stream()
            .map(ILoggingEvent::getFormattedMessage)
            .collect(Collectors.joining("\n"));
    assertThat(logged).contains("malformed");
    assertThat(logged).as("首条 operationId 可解析时应随日志带出").contains("op-m7-first");
    assertThat(logged).as("凭证探针不得进日志").doesNotContain("probe-password-42");
  }

  @Test
  void reconcileOpsSkipsNullReportEntries() {
    OperationEntity stranded = saveDeprovision("kg-stuck-5", OperationStatus.SENT);

    service.reconcileOps(
        AGENT_A,
        Arrays.asList(
            null, new AgentMessages.OpReport(stranded.getId(), "notReceived", null, null)));

    verify(repository)
        .updateStatus(
            eq(stranded.getId()), any(), eq(OperationStatus.CANCELLED), any(Instant.class));
  }

  @Test
  void reconcileTimeoutPropertyPlumbsIntoInvokes() {
    properties.setReconcileTimeout(Duration.ofSeconds(5));
    newService();
    when(snapshotRepository.findRefsByAgentId(AGENT_A)).thenReturn(List.of("ref-t1"));

    service.pushSnapshotRefs(AGENT_A);

    verify(jsonRpcServer)
        .invoke(
            eq(AGENT_A),
            eq("agent.reconcileSnapshots"),
            eq(List.of("ref-t1")),
            eq(Duration.ofSeconds(5)));
  }

  @Test
  void pushSnapshotRefsInvokesWithBareRefArray() {
    when(snapshotRepository.findRefsByAgentId(AGENT_A)).thenReturn(List.of("ref-1", "ref-2"));
    when(jsonRpcServer.invoke(
            eq(AGENT_A),
            eq("agent.reconcileSnapshots"),
            eq(List.of("ref-1", "ref-2")),
            eq(Duration.ofSeconds(30))))
        .thenReturn(successResponse("{\"removed\":1,\"skipped\":false}"));

    service.pushSnapshotRefs(AGENT_A);

    verify(jsonRpcServer)
        .invoke(
            eq(AGENT_A),
            eq("agent.reconcileSnapshots"),
            eq(List.of("ref-1", "ref-2")),
            eq(Duration.ofSeconds(30)));
  }

  @Test
  void pushSnapshotRefsSkipsSilentlyWhenAgentOffline() {
    when(snapshotRepository.findRefsByAgentId(AGENT_A)).thenReturn(List.of("ref-1"));
    when(jsonRpcServer.invoke(
            eq(AGENT_A), eq("agent.reconcileSnapshots"), any(), any(Duration.class)))
        .thenReturn(rpcFailure(IjsonrpcErrorCode.NO_CONNECTION));

    assertThatCode(() -> service.pushSnapshotRefs(AGENT_A)).doesNotThrowAnyException();
  }

  @Test
  void pushSnapshotRefsReturnsTrueWhenAccepted() throws Exception {
    when(snapshotRepository.findRefsByAgentId(AGENT_A)).thenReturn(List.of("ref-1"));
    when(jsonRpcServer.invoke(
            eq(AGENT_A), eq("agent.reconcileSnapshots"), any(), any(Duration.class)))
        .thenReturn(successResponse("{\"removed\":1,\"skipped\":false}"));

    Boolean accepted = service.pushSnapshotRefs(AGENT_A).get(2, TimeUnit.SECONDS);

    assertThat(accepted).isTrue();
  }

  @Test
  void pushSnapshotRefsReturnsFalseWhenBusyGateSkipped() throws Exception {
    when(snapshotRepository.findRefsByAgentId(AGENT_A)).thenReturn(List.of("ref-1"));
    when(jsonRpcServer.invoke(
            eq(AGENT_A), eq("agent.reconcileSnapshots"), any(), any(Duration.class)))
        .thenReturn(successResponse("{\"skipped\":true,\"deleted\":[]}"));

    Boolean accepted = service.pushSnapshotRefs(AGENT_A).get(2, TimeUnit.SECONDS);

    assertThat(accepted).isFalse();
  }

  @Test
  void pushSnapshotRefsCompletesExceptionallyOnRejection() throws Exception {
    when(snapshotRepository.findRefsByAgentId(AGENT_A)).thenReturn(List.of("ref-1"));
    when(jsonRpcServer.invoke(
            eq(AGENT_A), eq("agent.reconcileSnapshots"), any(), any(Duration.class)))
        .thenReturn(
            CompletableFuture.completedFuture(
                JsonRpcResponse.failure(1L, new JsonRpcError(-32601, "Method not found", null))));

    CompletableFuture<Boolean> pushed = service.pushSnapshotRefs(AGENT_A);

    assertThatThrownBy(() -> pushed.get(2, TimeUnit.SECONDS))
        .isInstanceOf(ExecutionException.class);
  }

  @Test
  void pushSnapshotRefsEmbeddedReachesInProcessReconciler(@TempDir Path tempDir) throws Exception {
    FileSystemSnapshotStore store = new FileSystemSnapshotStore(tempDir, 1024 * 1024);
    store.save("ref-orphan", "\"payload\":\"x\"}".getBytes(StandardCharsets.UTF_8));
    AgentSnapshotReconciler reconciler = new AgentSnapshotReconciler(tempDir);
    AgentStripeExecutor stripes = new AgentStripeExecutor();
    newServiceWith(reconciler, stripes);
    when(snapshotRepository.findRefsByAgentId(AgentSlotDriverResolver.EMBEDDED_AGENT_ID))
        .thenReturn(List.of());

    Boolean accepted =
        service
            .pushSnapshotRefs(AgentSlotDriverResolver.EMBEDDED_AGENT_ID)
            .get(2, TimeUnit.SECONDS);

    assertThat(accepted).as("内嵌直调对账被接受（非忙门跳过）").isTrue();
    reconciler.reconcile(java.util.Set.of(), Instant.now().plusSeconds(120));
    assertThat(Files.exists(tempDir.resolve("ref-orphan.snap"))).as("对账器按清单（空）清掉出窗孤儿文件").isFalse();

    verify(jsonRpcServer, never()).invoke(anyString(), anyString(), any(), any(Duration.class));
    verify(jsonRpcServer, never())
        .invoke(anyString(), anyString(), any(), any(Duration.class), any());
  }

  @Test
  void embeddedSnapshotPushHonorsBusyGateAndRequiredFieldRejectsNullParent(@TempDir Path tempDir)
      throws Exception {
    AgentStripeExecutor stripes = org.mockito.Mockito.mock(AgentStripeExecutor.class);
    org.mockito.Mockito.when(stripes.inflight()).thenReturn(1);
    newServiceWith(new AgentSnapshotReconciler(tempDir), stripes);
    when(snapshotRepository.findRefsByAgentId(AgentSlotDriverResolver.EMBEDDED_AGENT_ID))
        .thenReturn(List.of("ref-busy"));

    assertThat(
            service
                .pushSnapshotRefs(AgentSlotDriverResolver.EMBEDDED_AGENT_ID)
                .get(2, TimeUnit.SECONDS))
        .isFalse();
    org.assertj.core.api.Assertions.assertThatThrownBy(
            () ->
                org.springframework.test.util.ReflectionTestUtils.invokeMethod(
                    service, "requiredField", (Object) null, "missing", "test-result"))
        .isInstanceOf(com.wxcount.common.exception.InternalErrorException.class)
        .hasMessageContaining("missing");
  }

  @Test
  void pooledLateResultHandlersCoverMissingIdentityFailureAndUnknownAction() {
    newService();
    var handler =
        org.mockito.Mockito.mock(
            com.wxcount.kailash.engine.pool.service.PoolLateResultHandler.class);
    org.springframework.test.util.ReflectionTestUtils.setField(
        service, "poolFacade", providerOf(handler));
    OperationEntity operation =
        saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.CANCELLED);
    operation.setPayload("{}");

    org.springframework.test.util.ReflectionTestUtils.invokeMethod(
        service, "notifyPoolLateResult", operation, true, "{}");
    verify(handler, org.mockito.Mockito.never())
        .onLatePrepareResult(
            org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyLong(),
            org.mockito.ArgumentMatchers.anyBoolean(), org.mockito.ArgumentMatchers.anyString());

    operation.setPayload("{\"poolResourceId\":\"pool-1\",\"poolGeneration\":1,\"poolAttempt\":2}");
    org.mockito.Mockito.doThrow(new IllegalStateException("write failed"))
        .when(handler)
        .onLatePrepareResult("pool-1", 2L, true, "{}");
    org.assertj.core.api.Assertions.assertThatCode(
            () ->
                org.springframework.test.util.ReflectionTestUtils.invokeMethod(
                    service, "notifyPoolLateResult", operation, true, "{}"))
        .doesNotThrowAnyException();
    Object action =
        org.springframework.test.util.ReflectionTestUtils.invokeMethod(
            service, "poolActionOf", "{\"poolAction\":\"UNKNOWN\"}");
    assertThat(action).isEqualTo("none");
  }

  @Test
  void cancelledPooledAcquireLateResultIsForwarded() {
    newService();
    var handler =
        org.mockito.Mockito.mock(
            com.wxcount.kailash.engine.pool.service.PoolLateResultHandler.class);
    org.springframework.test.util.ReflectionTestUtils.setField(
        service, "poolFacade", providerOf(handler));
    OperationEntity operation =
        saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.CANCELLED);
    operation.setPayload("{\"poolResourceId\":\"pool-1\",\"poolGeneration\":1,\"poolAttempt\":2}");
    repository.save(operation);

    service.recordLateResult(AGENT_A, operation.getId(), true, "{}");

    verify(handler).onLatePrepareResult("pool-1", 2L, true, "{}");
  }

  @Test
  void pushSnapshotRefsEmbeddedWithoutHostCompletesExceptionally() {
    when(snapshotRepository.findRefsByAgentId(AgentSlotDriverResolver.EMBEDDED_AGENT_ID))
        .thenReturn(List.of("ref-1"));

    CompletableFuture<Boolean> pushed =
        service.pushSnapshotRefs(AgentSlotDriverResolver.EMBEDDED_AGENT_ID);

    assertThatThrownBy(() -> pushed.get(2, TimeUnit.SECONDS))
        .isInstanceOf(ExecutionException.class);
  }

  @Test
  void pushSnapshotRefsCustomEmbeddedIdRoutesEmbedded(@TempDir Path tempDir) throws Exception {
    FileSystemSnapshotStore store = new FileSystemSnapshotStore(tempDir, 1024 * 1024);
    store.save("ref-orphan", "x}".getBytes(StandardCharsets.UTF_8));
    AgentSnapshotReconciler reconciler = new AgentSnapshotReconciler(tempDir);
    AgentStripeExecutor stripes = new AgentStripeExecutor();
    EmbeddedAgentProperties embeddedProperties = new EmbeddedAgentProperties();
    embeddedProperties.setEmbeddedId("agent-embedded-eu");
    newServiceWith(embeddedProperties, reconciler, stripes);
    when(snapshotRepository.findRefsByAgentId("agent-embedded-eu")).thenReturn(List.of());

    Boolean accepted = service.pushSnapshotRefs("agent-embedded-eu").get(2, TimeUnit.SECONDS);

    assertThat(accepted).as("自定义 embedded-id 走内嵌直调且被接受").isTrue();
    reconciler.reconcile(java.util.Set.of(), Instant.now().plusSeconds(120));
    assertThat(Files.exists(tempDir.resolve("ref-orphan.snap"))).as("对账器按清单（空）清掉出窗孤儿文件").isFalse();

    verify(jsonRpcServer, never()).invoke(anyString(), anyString(), any(), any(Duration.class));
    verify(jsonRpcServer, never())
        .invoke(anyString(), anyString(), any(), any(Duration.class), any());
  }

  @Test
  void pushSnapshotRefsDefaultIdGoesWireOnceEmbeddedIdOverridden() throws Exception {
    EmbeddedAgentProperties embeddedProperties = new EmbeddedAgentProperties();
    embeddedProperties.setEmbeddedId("agent-embedded-eu");
    newServiceWith(embeddedProperties, null, null);
    when(snapshotRepository.findRefsByAgentId(AgentSlotDriverResolver.EMBEDDED_AGENT_ID))
        .thenReturn(List.of("ref-1"));
    when(jsonRpcServer.invoke(
            eq(AgentSlotDriverResolver.EMBEDDED_AGENT_ID),
            eq("agent.reconcileSnapshots"),
            any(),
            any(Duration.class)))
        .thenReturn(successResponse("{\"skipped\":false}"));

    Boolean accepted =
        service
            .pushSnapshotRefs(AgentSlotDriverResolver.EMBEDDED_AGENT_ID)
            .get(2, TimeUnit.SECONDS);

    assertThat(accepted).as("缺省约定值在覆写后按普通 agent 走 WS").isTrue();

    verify(jsonRpcServer, times(1))
        .invoke(
            eq(AgentSlotDriverResolver.EMBEDDED_AGENT_ID),
            eq("agent.reconcileSnapshots"),
            any(),
            any(Duration.class));
  }

  @Test
  void pushSnapshotRefsTreatsLegacyReceiptWithoutSkippedAsAccepted() throws Exception {
    when(snapshotRepository.findRefsByAgentId(AGENT_A)).thenReturn(List.of("ref-1"));
    when(jsonRpcServer.invoke(
            eq(AGENT_A), eq("agent.reconcileSnapshots"), any(), any(Duration.class)))
        .thenReturn(successResponse("{\"removed\":2}"));

    assertThat(service.pushSnapshotRefs(AGENT_A).get(2, TimeUnit.SECONDS)).isTrue();
  }

  @Test
  void pushSnapshotRefsTreatsScalarReceiptAsAccepted() throws Exception {
    when(snapshotRepository.findRefsByAgentId(AGENT_A)).thenReturn(List.of("ref-1"));
    when(jsonRpcServer.invoke(
            eq(AGENT_A), eq("agent.reconcileSnapshots"), any(), any(Duration.class)))
        .thenReturn(CompletableFuture.completedFuture(JsonRpcResponse.success(1, "ok")));

    assertThat(service.pushSnapshotRefs(AGENT_A).get(2, TimeUnit.SECONDS)).isTrue();
  }

  @Test
  void lateSnapshotSuccessTriggersSnapshotRefsPush() {
    OperationEntity snapshot =
        saveOperation(OperationType.SNAPSHOT, AGENT_A, OperationStatus.CANCELLED);
    when(snapshotRepository.findRefsByAgentId(AGENT_A)).thenReturn(List.of());

    service.recordLateResult(AGENT_A, snapshot.getId(), true, "{\"snapshotRef\":\"snap-late\"}");

    verify(jsonRpcServer)
        .invoke(eq(AGENT_A), eq("agent.reconcileSnapshots"), any(), any(Duration.class));
  }

  @Test
  void lateSnapshotFailureDoesNotTriggerSnapshotRefsPush() {
    OperationEntity failedSnapshot =
        saveOperation(OperationType.SNAPSHOT, AGENT_A, OperationStatus.CANCELLED);
    OperationEntity acquire =
        saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.CANCELLED);
    acquire.setPayload(acquirePayload(null));

    service.recordLateResult(
        AGENT_A, failedSnapshot.getId(), false, "{\"error\":{\"httpStatus\":500}}");
    service.recordLateResult(
        AGENT_A, acquire.getId(), true, acquireResult("kg-no-push", "slot-user-1"));

    verify(jsonRpcServer, never())
        .invoke(eq(AGENT_A), eq("agent.reconcileSnapshots"), any(), any(Duration.class));
  }

  @Test
  void recordLateResultFromResponseConvertsWireContract() {
    OperationEntity cancelled = saveDeprovision("kg-late", OperationStatus.CANCELLED);
    cancelled.setResult(null);

    service.recordLateResult(
        AGENT_A,
        cancelled.getId(),
        JsonRpcResponse.success(9, JSON.readTree(acquireResult("kg-late", "u-1"))));

    verify(repository).recordCancelledResult(eq(cancelled.getId()), anyString());
    verify(jsonRpcServer).sendResultAck(AGENT_A, cancelled.getId());
  }

  @Test
  void reconcileWithAgentInterruptedKeepsUnresolved() throws Exception {
    OperationEntity stranded = saveDeprovision("kg-stuck-i", OperationStatus.SENT);
    when(repository.findByAgentIdAndStatusIn(eq(AGENT_A), any())).thenReturn(List.of(stranded));
    CompletableFuture<Thread> waiterReady = new CompletableFuture<>();
    CompletableFuture<Void> allowInterrupterExit = new CompletableFuture<>();
    when(jsonRpcServer.invoke(eq(AGENT_A), eq("agent.reconcileOps"), any(), any(Duration.class)))
        .thenAnswer(
            invocation -> {
              waiterReady.complete(Thread.currentThread());
              return new CompletableFuture<>();
            });
    Future<?> interrupter =
        executor.submit(
            () -> {
              waiterReady.orTimeout(5, TimeUnit.SECONDS).join().interrupt();
              allowInterrupterExit.join();
            });

    assertDoesNotThrow(() -> service.reconcileWithAgent(AGENT_A));

    assertThat(Thread.interrupted()).as("service restores the interrupt flag").isTrue();
    allowInterrupterExit.complete(null);
    assertThat(stranded.getStatus()).isEqualTo(OperationStatus.SENT);
    assertDoesNotThrow(() -> interrupter.get(1, TimeUnit.SECONDS));
  }

  @Test
  void reconcileCompletedWithInvalidOutcomeIsSkipped() {
    OperationEntity stranded = saveDeprovision("kg-weird", OperationStatus.SENT);

    service.reconcileOps(
        AGENT_A, List.of(new AgentMessages.OpReport(stranded.getId(), "completed", "WEIRD", null)));

    assertThat(stranded.getStatus()).isEqualTo(OperationStatus.SENT);

    verify(repository, never())
        .updateStatus(
            anyString(),
            any(),
            any(),
            any());

  }

  @Test
  void reconcileReportWithNullStateIsSkipped() {
    OperationEntity stranded = saveDeprovision("kg-null-state", OperationStatus.SENT);

    service.reconcileOps(
        AGENT_A, List.of(new AgentMessages.OpReport(stranded.getId(), null, null, null)));

    assertThat(stranded.getStatus()).isEqualTo(OperationStatus.SENT);
  }

  @Test
  void lateAcquireWithoutUsableResourceNameCannotCompensate() {
    OperationEntity missing =
        saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.CANCELLED);
    OperationEntity nonString =
        saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.CANCELLED);

    service.recordLateResult(AGENT_A, missing.getId(), true, "{\"credentials\":{}}");
    service.recordLateResult(AGENT_A, nonString.getId(), true, "{\"resourceName\":42}");

    assertThat(deprovisions()).isEmpty();
    verify(jsonRpcServer, times(1)).sendResultAck(AGENT_A, missing.getId());
    verify(jsonRpcServer, times(1)).sendResultAck(AGENT_A, nonString.getId());
  }

  @Test
  void recordLateResultFromErrorResponseWrapsErrorData() {
    OperationEntity cancelled = saveDeprovision("kg-late-f", OperationStatus.CANCELLED);
    cancelled.setResult(null);

    service.recordLateResult(
        AGENT_A,
        cancelled.getId(),
        JsonRpcResponse.failure(
            9L,
            new JsonRpcError(
                -32000,
                "peer error",
                JSON.readTree(
                    "{\"httpStatus\":500,\"messageKey\":\"kailash.internal_error\",\"message\":\"boom\"}"))));

    assertThat(cancelled.getStatus()).isEqualTo(OperationStatus.CANCELLED);
    assertThat(cancelled.getResult())
        .isEqualTo(
            "{\"error\":{\"httpStatus\":500,\"messageKey\":\"kailash.internal_error\",\"message\":\"boom\"}}");
    verify(jsonRpcServer).sendResultAck(AGENT_A, cancelled.getId());
  }

  @Test
  void snapshotSizeBytesMatchesRowByRef() {
    OperationEntity older = saveSnapshot();
    older.setResult("{\"snapshotRef\":\"ref-old\",\"sizeBytes\":11}");
    OperationEntity newer = saveSnapshot();
    newer.setResult("{\"snapshotRef\":\"ref-new\",\"sizeBytes\":42}");

    assertThat(service.snapshotSizeBytes(SLOT_ID, "ref-new")).isEqualTo(42L);
    assertThat(service.snapshotSizeBytes(SLOT_ID, "ref-old")).isEqualTo(11L);
    assertThat(service.snapshotSizeBytes(SLOT_ID, "ref-absent")).isNull();

    newer.setResult("{\"snapshotRef\":\"ref-new\"}");
    assertThat(service.snapshotSizeBytes(SLOT_ID, "ref-new")).isNull();
  }

  private static final String ACQUIRE_RESULT_REAL =
      "{\"credentials\":{\"username\":\"kg_shared\",\"password\":\"pw\"},"
          + "\"resourceName\":\"kg_12345678_real\",\"connection\":{\"category\":\"engine-test\"}}";

  private OperationEntity saveAcquire(OperationStatus status, String result, Instant finishedAt) {
    OperationEntity row = saveOperation(OperationType.ACQUIRE, AGENT_A, status);
    row.setResult(result);
    row.setFinishedAt(finishedAt);
    return row;
  }

  @Test
  void latestSucceededAcquireResult_returnsNewestSucceededRow() {
    newServiceWithAcquireResultMapper();
    saveAcquire(
        OperationStatus.SUCCEEDED,
        "{\"credentials\":{\"username\":\"old\"},\"resourceName\":\"kg_old\"}",
        Instant.parse("2026-01-01T00:00:10Z"));
    saveAcquire(
        OperationStatus.SUCCEEDED, ACQUIRE_RESULT_REAL, Instant.parse("2026-01-01T00:00:30Z"));

    Optional<AcquireResult> out = service.latestSucceededAcquireResult(SLOT_ID);

    assertThat(out).isPresent();
    assertThat(out.get().resourceName()).isEqualTo("kg_12345678_real");
    assertThat(out.get().credentials().username()).isEqualTo("kg_shared");
    assertThat(out.get().credentials().password()).isEqualTo("pw");
    assertThat(out.get().connection()).isInstanceOf(EngineTestConnection.class);
  }

  @Test
  void latestSucceededAcquireResult_ignoresFailedAndCancelledRows() {
    newServiceWithAcquireResultMapper();
    saveAcquire(
        OperationStatus.SUCCEEDED,
        "{\"resourceName\":\"kg_succeeded\"}",
        Instant.parse("2026-01-01T00:00:10Z"));
    saveAcquire(OperationStatus.FAILED, "{\"error\":{}}", Instant.parse("2026-01-01T00:00:20Z"));
    saveAcquire(
        OperationStatus.CANCELLED,
        "{\"resourceName\":\"kg_late_success\"}",
        Instant.parse("2026-01-01T00:00:40Z"));

    assertThat(service.latestSucceededAcquireResult(SLOT_ID))
        .hasValueSatisfying(out -> assertThat(out.resourceName()).isEqualTo("kg_succeeded"));

    operations.clear();
    saveAcquire(
        OperationStatus.CANCELLED, ACQUIRE_RESULT_REAL, Instant.parse("2026-01-01T00:00:40Z"));
    assertThat(service.latestSucceededAcquireResult(SLOT_ID)).isEmpty();
  }

  @Test
  void latestFailedAcquireRecovery_readsRealWriteBack() {
    newServiceWithAcquireResultMapper();
    saveAcquire(
        OperationStatus.FAILED,
        """
        {"error":{"httpStatus":500,"acquireRecovery":{
          "resourceName":"kg_failed_real",
          "credentials":{"username":"failed-user","password":"failed-pw","token":null}}}}
        """,
        Instant.parse("2026-01-01T00:00:30Z"));

    Optional<AcquireResult> out = service.latestFailedAcquireRecovery(SLOT_ID);

    assertThat(out).isPresent();
    assertThat(out.get().resourceName()).isEqualTo("kg_failed_real");
    assertThat(out.get().credentials().username()).isEqualTo("failed-user");
    assertThat(out.get().credentials().password()).isEqualTo("failed-pw");
    assertThat(out.get().connection()).isNull();
  }

  @Test
  void latestFailedAcquireRecovery_withoutRecoveryReturnsEmpty() {
    saveAcquire(
        OperationStatus.FAILED,
        "{\"error\":{\"httpStatus\":500,\"messageKey\":\"driver failed\"}}",
        Instant.parse("2026-01-01T00:00:30Z"));

    assertThat(service.latestFailedAcquireRecovery(SLOT_ID)).isEmpty();
  }

  @Test
  void latestFailedAcquireRecovery_nullResultReturnsEmpty() {
    saveAcquire(OperationStatus.FAILED, null, Instant.parse("2026-01-01T00:00:30Z"));

    assertThat(service.latestFailedAcquireRecovery(SLOT_ID)).isEmpty();
  }

  @Test
  void latestFailedAcquireRecovery_malformedJsonFailsFastWithoutLeakingResult() {
    saveAcquire(OperationStatus.FAILED, "secret-not-json", Instant.parse("2026-01-01T00:00:30Z"));

    assertThatThrownBy(() -> service.latestFailedAcquireRecovery(SLOT_ID))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("corrupt FAILED ACQUIRE acquireRecovery")
        .hasMessageNotContaining("secret-not-json");
  }

  @Test
  void latestFailedAcquireRecovery_malformedResourceNameFailsFast() {
    saveAcquire(
        OperationStatus.FAILED,
        "{\"error\":{\"acquireRecovery\":{\"resourceName\":\" \",\"credentials\":null}}}",
        Instant.parse("2026-01-01T00:00:30Z"));

    assertThatThrownBy(() -> service.latestFailedAcquireRecovery(SLOT_ID))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("resourceName");
  }

  @Test
  void latestFailedAcquireRecovery_unreadableCredentialsFailsFast() {
    saveAcquire(
        OperationStatus.FAILED,
        "{\"error\":{\"acquireRecovery\":{\"resourceName\":\"kg-real\",\"credentials\":\"bad\"}}}",
        Instant.parse("2026-01-01T00:00:30Z"));

    assertThatThrownBy(() -> service.latestFailedAcquireRecovery(SLOT_ID))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("credentials");
  }

  @Test
  void latestFailedAcquireRecovery_acceptsBareErrorAndNullCredentials() {
    saveAcquire(
        OperationStatus.FAILED,
        "{\"acquireRecovery\":{\"resourceName\":\"kg-bare\",\"credentials\":null}}",
        Instant.parse("2026-01-01T00:00:30Z"));

    assertThat(service.latestFailedAcquireRecovery(SLOT_ID))
        .hasValueSatisfying(
            out -> {
              assertThat(out.resourceName()).isEqualTo("kg-bare");
              assertThat(out.credentials()).isNull();
            });
  }

  @Test
  void lateAcquireCleanupFailureWithMalformedRecoveryDoesNotCompensate() {
    OperationEntity operation =
        saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.CANCELLED);
    operation.setPayload(acquirePayload(null));

    service.recordLateResult(
        AGENT_A,
        operation.getId(),
        false,
        "{\"error\":{\"httpStatus\":500,\"acquireRecovery\":{\"resourceName\":\""
            + " \",\"credentials\":null}}}");

    assertThat(deprovisions()).isEmpty();
    verify(jsonRpcServer, never()).invoke(eq(AGENT_A), eq("slot.deprovision"), any(), any(), any());
  }

  @Test
  void lateAcquireCleanupFailureWithActiveDeprovisionDoesNotDuplicateCompensation() {
    OperationEntity operation =
        saveOperation(OperationType.ACQUIRE, AGENT_A, OperationStatus.CANCELLED);
    operation.setPayload(acquirePayload(null));
    saveDeprovision("kg-active", OperationStatus.SENT);

    service.recordLateResult(
        AGENT_A,
        operation.getId(),
        false,
        """
        {"error":{"httpStatus":500,"acquireRecovery":{
          "resourceName":"kg-active","credentials":{"username":"u1","password":"p1","token":null}}}}
        """);

    assertThat(deprovisions()).hasSize(1);
  }

  @Test
  void remoteFailureWithMalformedAcquireRecoveryKeepsOriginalFailure() {
    ObjectNode error = JSON.createObjectNode();
    error.put("httpStatus", 500);
    error.put("messageKey", "java.lang.IllegalStateException");
    error.put("message", "original failure");
    error.putObject("acquireRecovery").putNull("resourceName");
    when(jsonRpcServer.invoke(anyString(), anyString(), any(), any(Duration.class), any()))
        .thenReturn(
            CompletableFuture.completedFuture(
                JsonRpcResponse.failure(1L, new JsonRpcError(-32000, "peer error", error))));

    assertThatThrownBy(
            () ->
                service.executeAndAwait(
                    "acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("original failure")
        .satisfies(
            exception ->
                assertThat(exception.getSuppressed())
                    .noneMatch(AcquireRecoveryException.class::isInstance));
  }

  @Test
  void remoteFailureWithNullRecoveryCredentialsAttachesMarker() {
    ObjectNode error = JSON.createObjectNode();
    error.put("httpStatus", 500);
    error.put("messageKey", "java.lang.IllegalStateException");
    error.put("message", "original failure");
    ObjectNode recovery = error.putObject("acquireRecovery");
    recovery.put("resourceName", "kg-no-credentials");
    recovery.putNull("credentials");
    when(jsonRpcServer.invoke(anyString(), anyString(), any(), any(Duration.class), any()))
        .thenReturn(
            CompletableFuture.completedFuture(
                JsonRpcResponse.failure(1L, new JsonRpcError(-32000, "peer error", error))));

    assertThatThrownBy(
            () ->
                service.executeAndAwait(
                    "acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
        .isInstanceOf(InternalErrorException.class)
        .satisfies(
            exception -> {
              AcquireRecoveryException marker =
                  Arrays.stream(exception.getSuppressed())
                      .filter(AcquireRecoveryException.class::isInstance)
                      .map(AcquireRecoveryException.class::cast)
                      .findFirst()
                      .orElseThrow();
              assertThat(marker.acquireResult().resourceName()).isEqualTo("kg-no-credentials");
              assertThat(marker.acquireResult().credentials()).isNull();
            });
  }

  @Test
  void latestSucceededAcquireResult_noRows_returnsEmpty() {
    newServiceWithAcquireResultMapper();

    assertThat(service.latestSucceededAcquireResult(SLOT_ID)).isEmpty();
  }

  @Test
  void latestSucceededAcquireResult_corruptResult_failsFast() {
    newServiceWithAcquireResultMapper();

    saveAcquire(
        OperationStatus.SUCCEEDED, "{\"resourceName\":", Instant.parse("2026-01-01T00:00:10Z"));
    assertThatThrownBy(() -> service.latestSucceededAcquireResult(SLOT_ID))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("SUCCEEDED ACQUIRE")
        .hasMessageContaining("test-op-1");

    operations.clear();
    saveAcquire(OperationStatus.SUCCEEDED, null, Instant.parse("2026-01-01T00:00:10Z"));
    assertThatThrownBy(() -> service.latestSucceededAcquireResult(SLOT_ID))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("no result");

    operations.clear();
    saveAcquire(
        OperationStatus.SUCCEEDED,
        "{\"resourceName\":\"kg_x\",\"connection\":{\"category\":\"unregistered-cat\"}}",
        Instant.parse("2026-01-01T00:00:10Z"));
    assertThatThrownBy(() -> service.latestSucceededAcquireResult(SLOT_ID))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("SUCCEEDED ACQUIRE");
  }

  @Test
  void latestSucceededAcquireResult_unusableResult_failsFast() {
    newServiceWithAcquireResultMapper();
    for (String unusable :
        List.of(
            "null",
            "{}",
            "{\"resourceName\":\" \"}",
            "{\"credentials\":{\"username\":\"kg_shared\",\"password\":\"pw\"}}")) {
      operations.clear();
      OperationEntity row =
          saveAcquire(OperationStatus.SUCCEEDED, unusable, Instant.parse("2026-01-01T00:00:10Z"));

      assertThatThrownBy(() -> service.latestSucceededAcquireResult(SLOT_ID))
          .as("unusable result must fail fast: %s", unusable)
          .isInstanceOf(InternalErrorException.class)
          .satisfies(
              error ->
                  assertThat(((InternalErrorException) error).getErrorCode())
                      .isEqualTo(SystemErrorCode.ILLEGAL_STATE))
          .hasMessageContaining("SUCCEEDED ACQUIRE")
          .hasMessageContaining(SLOT_ID)
          .hasMessageContaining(row.getId())
          .satisfies(error -> assertThat(error.getCause()).as("无异常链").isNull());
    }
  }

  @Test
  void latestSucceededAcquireResult_parseFailure_leaksNoResultContent() {
    newServiceWithAcquireResultMapper();
    String secret = "SECRET-PW-" + Integer.toHexString(0x9f3a7c);
    String passwordKey = "\"password\"";
    String malformed =
        "{\"credentials\":{\"username\":\"kg_shared\","
            + passwordKey
            + "\""
            + secret
            + "\"},\"resourceName\":}";
    OperationEntity row =
        saveAcquire(OperationStatus.SUCCEEDED, malformed, Instant.parse("2026-01-01T00:00:10Z"));

    assertThatThrownBy(() -> service.latestSucceededAcquireResult(SLOT_ID))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("SUCCEEDED ACQUIRE")
        .hasMessageContaining(SLOT_ID)
        .hasMessageContaining(row.getId())

        .hasMessageMatching(
            "(?s).*tools\\.jackson\\.[A-Za-z.]+Exception at line 1, column [0-9]+.*")
        .hasMessageNotContaining(secret)
        .hasMessageNotContaining(passwordKey)
        .hasMessageNotContaining("kg_shared")
        .hasMessageNotContaining(malformed)
        .satisfies(error -> assertThat(error.getCause()).as("原始 JacksonException 不得进异常链").isNull())
        .satisfies(error -> assertThat(error.getSuppressed()).as("无 suppressed").isEmpty());
  }

  private static SlotEntity allocatingSlot() {
    SlotEntity slot = new SlotEntity();
    slot.setCategory("engine-test");
    slot.setSpec(new EngineTestSlotSpec("kg-spec", null));
    slot.setStatus(SlotStatus.ALLOCATING);
    slot.setResourceName("kg-real");
    slot.setCredentials(new SlotCredentials("slot-user", "slot-pass", null));
    slot.setTenantId("tenant-a");
    slot.setCredentialGroupId(91L);
    return slot;
  }

  private void newService() {
    newServiceWith(new EmbeddedAgentProperties(), null, null);
  }

  private void newServiceWith(AgentSnapshotReconciler reconciler, AgentStripeExecutor stripes) {
    newServiceWith(new EmbeddedAgentProperties(), reconciler, stripes);
  }

  private void newServiceWith(
      EmbeddedAgentProperties embeddedProperties,
      AgentSnapshotReconciler reconciler,
      AgentStripeExecutor stripes) {
    newServiceWith(embeddedProperties, JSON, reconciler, stripes);
  }

  private void newServiceWith(
      EmbeddedAgentProperties embeddedProperties,
      ObjectMapper mapper,
      AgentSnapshotReconciler reconciler,
      AgentStripeExecutor stripes) {
    service =
        new AgentOperationService(
            repository,
            slotRepository,
            snapshotRepository,
            properties,
            poolProperties,
            embeddedProperties,
            mapper,
            auditService,
            auditEventRepository,
            jsonRpcServer,
            metrics,
            reconciler == null ? emptyProvider() : providerOf(reconciler),
            stripes == null ? emptyProvider() : providerOf(stripes),
            emptyProvider());
  }

  private void newServiceWithAcquireResultMapper() {
    newServiceWith(
        new EmbeddedAgentProperties(),
        JsonMapper.builder().registerSubtypes(EngineTestConnection.class).build(),
        null,
        null);
  }

  private static <T> ObjectProvider<T> providerOf(T value) {
    return new ObjectProvider<>() {
      @Override
      public T getObject() {
        return value;
      }

      @Override
      public T getIfAvailable() {
        return value;
      }
    };
  }

  private static <T> ObjectProvider<T> emptyProvider() {
    return new ObjectProvider<>() {
      @Override
      public T getObject() {
        throw new NoSuchElementException("no embedded host in unit tests");
      }

      @Override
      public T getIfAvailable() {
        return null;
      }
    };
  }

  private void stubInvokeIncomplete() {

    when(jsonRpcServer.invoke(anyString(), anyString(), any(), any(Duration.class), any()))
        .thenReturn(new CompletableFuture<>());
  }

  private static CompletableFuture<JsonRpcResponse> successResponse(String resultJson) {
    return CompletableFuture.completedFuture(
        JsonRpcResponse.success(1, resultJson == null ? null : JSON.readTree(resultJson)));
  }

  private static CompletableFuture<JsonRpcResponse> failureResponse(
      int httpStatus, String messageKey, String message) {
    String data =
        "{\"httpStatus\":"
            + httpStatus
            + ",\"messageKey\":\""
            + messageKey
            + "\",\"message\":\""
            + message
            + "\"}";
    return CompletableFuture.completedFuture(
        JsonRpcResponse.failure(1L, new JsonRpcError(-32000, "peer error", JSON.readTree(data))));
  }

  private static CompletableFuture<JsonRpcResponse> failureResponse(
      int httpStatus, String messageKey, String message, Object[] args) {
    ObjectNode error = JSON.createObjectNode();
    error.put("httpStatus", httpStatus);
    error.put("messageKey", messageKey);
    error.put("message", message);
    error.set("args", JSON.valueToTree(args));
    return CompletableFuture.completedFuture(
        JsonRpcResponse.failure(1L, new JsonRpcError(-32000, "peer error", error)));
  }

  private static CompletableFuture<JsonRpcResponse> credentialGroupInProgressResponse() {
    ObjectNode error = JSON.createObjectNode();
    error.put("httpStatus", 409);
    error.put("messageKey", "kailash.slot.transitional");
    error.put("message", "credential group 17 is creating or releasing");
    error.put("credentialGroupInProgress", true);
    return CompletableFuture.completedFuture(
        JsonRpcResponse.failure(1L, new JsonRpcError(-32000, "peer error", error)));
  }

  private static CompletableFuture<JsonRpcResponse> rpcFailure(IjsonrpcErrorCode code) {
    return CompletableFuture.failedFuture(new JsonRpcException(code, "test " + code));
  }

  private static JsonRpcException rpcFailureWithSize(
      IjsonrpcErrorCode code, long bytes, long limit) {
    JsonRpcException exception = mock(JsonRpcException.class);
    when(exception.getErrorCode()).thenReturn(code);
    when(exception.messageBytes()).thenReturn(bytes);
    when(exception.messageLimit()).thenReturn(limit);
    return exception;
  }

  private OperationEntity saveOperation(OperationType op, String agentId, OperationStatus status) {
    int sequence = ids.incrementAndGet();
    OperationEntity operation = new OperationEntity();
    operation.setId("test-op-" + sequence);
    operation.setSlotId(SLOT_ID);
    operation.setOp(op);
    operation.setAgentId(agentId);
    operation.setInstanceName(INSTANCE);
    operation.setPayload(acquirePayload(null));
    operation.setStatus(status);
    operation.setCreatedAt(Instant.parse("2026-01-01T00:00:00Z").plusSeconds(sequence));
    if (status == OperationStatus.CANCELLED
        || status == OperationStatus.SUCCEEDED
        || status == OperationStatus.FAILED) {
      operation.setFinishedAt(operation.getCreatedAt());
    }
    return repository.save(operation);
  }

  private OperationEntity saveDeprovision(String resourceName, OperationStatus status) {
    OperationEntity operation = saveOperation(OperationType.DEPROVISION, AGENT_A, status);
    operation.setPayload(deprovisionPayload(resourceName, false));
    return operation;
  }

  private OperationEntity saveSnapshot() {
    return saveOperation(OperationType.SNAPSHOT, AGENT_A, OperationStatus.SUCCEEDED);
  }

  private OperationEntity onlyOperation() {
    assertThat(operations).hasSize(1);
    return operations.values().iterator().next();
  }

  private OperationEntity onlyDeprovision() {
    List<OperationEntity> candidates = deprovisions();
    assertThat(candidates).hasSize(1);
    return candidates.getFirst();
  }

  private List<OperationEntity> deprovisions() {
    return operations.values().stream()
        .filter(candidate -> candidate.getOp() == OperationType.DEPROVISION)
        .sorted(Comparator.comparing(OperationEntity::getId))
        .toList();
  }

  private static String acquirePayload(String snapshotRef) {
    return acquirePayload(snapshotRef, null);
  }

  private static String acquirePayload(String snapshotRef, String tenantIdJsonLiteral) {
    return "{\"category\":\"postgresql\",\"spec\":{\"category\":\"postgresql\"}"
        + (snapshotRef == null ? "" : ",\"snapshotRef\":\"" + snapshotRef + "\"")
        + (tenantIdJsonLiteral == null ? "" : ",\"tenantId\":" + tenantIdJsonLiteral)
        + "}";
  }

  private static String pooledAcquirePayload() {
    return "{\"category\":\"postgresql\",\"spec\":{\"category\":\"postgresql\"},"
        + "\"resourceName\":\"kp_old\",\"poolResourceId\":\"pool-cancelled\","
        + "\"poolGeneration\":4,\"poolAttempt\":2,\"poolNextSchema\":\"kp_next\","
        + "\"poolNextRole\":\"kp_role\",\"poolNextPassword\":\"next-secret\"}";
  }

  private static String acquireResult(String resourceName, String slotUsername) {
    return "{\"resourceName\":\""
        + resourceName
        + "\",\"credentials\":{\"username\":\""
        + slotUsername
        + "\",\"password\":\"secret\"}}";
  }

  private static String deprovisionPayload(String resourceName, boolean compensation) {
    return "{\"category\":\"postgresql\",\"spec\":{\"category\":\"postgresql\"}"
        + ",\"resourceName\":\""
        + resourceName
        + "\",\"slotUsername\":\"slot-user-1\""
        + (compensation ? ",\"compensation\":true" : "")
        + "}";
  }

  private static String compensationPayload(String resourceName) {
    return deprovisionPayload(resourceName, true);
  }

  private void stubRepository() {
    when(repository.save(any(OperationEntity.class)))
        .thenAnswer(
            invocation -> {
              OperationEntity operation = invocation.getArgument(0);
              statusesAtSave.add(operation.getStatus());
              operations.put(operation.getId(), operation);
              return operation;
            });
    when(repository.findById(anyString()))
        .thenAnswer(invocation -> Optional.ofNullable(operations.get(invocation.getArgument(0))));
    when(repository.findAll()).thenAnswer(invocation -> List.copyOf(operations.values()));
    doAnswer(
            invocation -> {
              operations.remove(invocation.getArgument(0, String.class));
              return null;
            })
        .when(repository)
        .deleteById(anyString());
    when(repository.updateStatus(anyString(), any(), any(), any()))
        .thenAnswer(
            invocation -> {
              OperationEntity operation = operations.get(invocation.getArgument(0, String.class));
              @SuppressWarnings("unchecked")
              Iterable<OperationStatus> expected = invocation.getArgument(1, Iterable.class);
              if (operation == null || !contains(expected, operation.getStatus())) {
                return 0;
              }
              operation.setStatus(invocation.getArgument(2, OperationStatus.class));
              operation.setFinishedAt(invocation.getArgument(3, Instant.class));
              return 1;
            });
    when(repository.complete(
            anyString(), any(), any(OperationStatus.class), any(), any(Instant.class)))
        .thenAnswer(
            invocation -> {
              OperationEntity operation = operations.get(invocation.getArgument(0, String.class));
              @SuppressWarnings("unchecked")
              Iterable<OperationStatus> expected = invocation.getArgument(1, Iterable.class);
              if (operation == null || !contains(expected, operation.getStatus())) {
                return 0;
              }
              operation.setStatus(invocation.getArgument(2, OperationStatus.class));
              operation.setResult(invocation.getArgument(3, String.class));
              operation.setFinishedAt(invocation.getArgument(4, Instant.class));
              return 1;
            });
    when(repository.recordCancelledResult(anyString(), any()))
        .thenAnswer(
            invocation -> {
              OperationEntity operation = operations.get(invocation.getArgument(0, String.class));
              if (operation == null
                  || operation.getStatus() != OperationStatus.CANCELLED
                  || operation.getResult() != null) {
                return 0;
              }
              operation.setResult(invocation.getArgument(1, String.class));
              return 1;
            });
    when(repository.findBySlotIdAndOpAndStatusIn(anyString(), any(), any()))
        .thenAnswer(
            invocation -> {
              @SuppressWarnings("unchecked")
              List<OperationStatus> statuses = invocation.getArgument(2, List.class);
              return operations.values().stream()
                  .filter(
                      operation ->
                          operation.getSlotId().equals(invocation.getArgument(0, String.class))
                              && operation.getOp() == invocation.getArgument(1, OperationType.class)
                              && contains(statuses, operation.getStatus()))
                  .toList();
            });
    when(repository.findByOpAndStatusAndCreatedAtBefore(any(), any(), any(Instant.class)))
        .thenAnswer(
            invocation ->
                operations.values().stream()
                    .filter(
                        operation ->
                            operation.getOp() == invocation.getArgument(0, OperationType.class)
                                && operation.getStatus()
                                    == invocation.getArgument(1, OperationStatus.class)
                                && operation
                                    .getCreatedAt()
                                    .isBefore((Instant) invocation.getArgument(2)))
                    .toList());
    when(repository.findByStatusInAndCreatedAtBefore(any(), any(Instant.class)))
        .thenAnswer(
            invocation -> {
              @SuppressWarnings("unchecked")
              List<OperationStatus> statuses = invocation.getArgument(0, List.class);
              return operations.values().stream()
                  .filter(
                      operation ->
                          contains(statuses, operation.getStatus())
                              && operation
                                  .getCreatedAt()
                                  .isBefore((Instant) invocation.getArgument(1)))
                  .toList();
            });
    when(auditEventRepository.existsByEventTypeAndResourceNameAndOccurredAtAfter(
            anyString(), anyString(), any(Instant.class)))
        .thenReturn(false);
  }

  private static boolean contains(Iterable<OperationStatus> statuses, OperationStatus actual) {
    for (OperationStatus status : statuses) {
      if (status == actual) {
        return true;
      }
    }
    return false;
  }

  private String awaitFirstOperationId() throws InterruptedException {
    long deadline = System.currentTimeMillis() + 5_000;
    while (operations.isEmpty() && System.currentTimeMillis() < deadline) {
      Thread.sleep(10);
    }
    assertThat(operations).isNotEmpty();
    return operations.keySet().iterator().next();
  }

  @Test
  void snapshotSizeBytes_returnsSizeFromMatchingRow() {
    OperationEntity row = new OperationEntity();
    row.setId("snap-op-1");
    row.setSlotId(SLOT_ID);
    row.setOp(OperationType.SNAPSHOT);
    row.setAgentId(AGENT_A);
    row.setStatus(OperationStatus.SUCCEEDED);
    row.setResult("{\"snapshotRef\":\"snap-ref-1\",\"sizeBytes\":4096}");
    when(repository.findBySlotIdAndOpAndStatusIn(
            SLOT_ID, OperationType.SNAPSHOT, List.of(OperationStatus.SUCCEEDED)))
        .thenReturn(List.of(row));

    assertThat(service.snapshotSizeBytes(SLOT_ID, "snap-ref-1")).isEqualTo(4096L);
  }

  @Test
  void snapshotSizeBytes_noMatchingRow_returnsNull() {
    when(repository.findBySlotIdAndOpAndStatusIn(
            SLOT_ID, OperationType.SNAPSHOT, List.of(OperationStatus.SUCCEEDED)))
        .thenReturn(List.of());

    assertThat(service.snapshotSizeBytes(SLOT_ID, "snap-ref-x")).isNull();
  }

  @Test
  void remoteFailureWithArgsRestoresPerStatusExceptions() {
    record Arm(int status, Class<? extends BaseException> type, ErrorCode code) {}

    List<Arm> arms =
        List.of(
            new Arm(400, BadRequestException.class, KailashErrorCode.INVALID_ARGUMENT),
            new Arm(401, UnauthorizedException.class, AuthErrorCode.UNAUTHENTICATED),
            new Arm(403, ForbiddenException.class, AuthErrorCode.FORBIDDEN),
            new Arm(404, NotFoundException.class, SystemErrorCode.RESOURCE_NOT_FOUND),
            new Arm(409, ConflictException.class, SystemErrorCode.CONCURRENT_MODIFICATION),
            new Arm(410, BusinessException.class, SlotErrorCode.SLOT_TTL_EXPIRED),
            new Arm(422, UnprocessableEntityException.class, KailashErrorCode.UNPROCESSABLE_ENTITY),
            new Arm(429, RateLimitException.class, KailashErrorCode.RATE_LIMITED),
            new Arm(504, GatewayTimeoutException.class, KailashErrorCode.GATEWAY_TIMEOUT));
    for (Arm arm : arms) {
      BaseException embedded =
          new InternalErrorException(SystemErrorCode.INTERNAL_ERROR, "probe", new Object[] {"a1"});
      when(jsonRpcServer.invoke(anyString(), anyString(), any(), any(Duration.class), any()))
          .thenReturn(
              failureResponse(
                  arm.status(),
                  arm.code().messageKey(),
                  embedded.getMessage(),
                  new Object[] {"a1"}));
      assertThatThrownBy(
              () ->
                  service.executeAndAwait(
                      "acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
          .as("status %s", arm.status())
          .isInstanceOf(arm.type())
          .satisfies(
              exception ->
                  assertThat(((BaseException) exception).getErrorCode()).isEqualTo(arm.code()));
    }
  }

  @Test
  void invokeFailure_wrappedRpcException_stillClassifiedDisconnected() {
    when(jsonRpcServer.invoke(anyString(), anyString(), any(), any(Duration.class), any()))
        .thenReturn(
            CompletableFuture.failedFuture(
                new IllegalStateException(
                    "dispatch wrapper",
                    new JsonRpcException(IjsonrpcErrorCode.NO_CONNECTION, "wrapped"))));

    assertThatThrownBy(
            () ->
                service.executeAndAwait(
                    "acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
        .isInstanceOf(ServiceUnavailableException.class)
        .hasMessageContaining("not connected");
    verify(repository).deleteById(anyString());
  }

  @Test
  void snapshotSizeBytes_skipsNullResultRows() {
    OperationEntity legacy = new OperationEntity();
    legacy.setId("snap-op-null");
    legacy.setSlotId(SLOT_ID);
    legacy.setOp(OperationType.SNAPSHOT);
    legacy.setAgentId(AGENT_A);
    legacy.setStatus(OperationStatus.SUCCEEDED);
    OperationEntity match = new OperationEntity();
    match.setId("snap-op-2");
    match.setSlotId(SLOT_ID);
    match.setOp(OperationType.SNAPSHOT);
    match.setAgentId(AGENT_A);
    match.setStatus(OperationStatus.SUCCEEDED);
    match.setResult("{\"snapshotRef\":\"snap-ref-2\",\"sizeBytes\":128}");
    when(repository.findBySlotIdAndOpAndStatusIn(
            SLOT_ID, OperationType.SNAPSHOT, List.of(OperationStatus.SUCCEEDED)))
        .thenReturn(List.of(legacy, match));

    assertThat(service.snapshotSizeBytes(SLOT_ID, "snap-ref-2")).isEqualTo(128L);
  }

  @Test
  void remoteFailureWithArgs_coversFallbackArms() {
    record Arm(int status, Class<? extends BaseException> type, ErrorCode code) {}

    List<Arm> arms =
        List.of(
            new Arm(500, InternalErrorException.class, KailashErrorCode.INTERNAL_ERROR),
            new Arm(503, ServiceUnavailableException.class, KailashErrorCode.SERVICE_UNAVAILABLE),
            new Arm(418, ServiceUnavailableException.class, KailashErrorCode.SERVICE_UNAVAILABLE));
    for (Arm arm : arms) {
      when(jsonRpcServer.invoke(anyString(), anyString(), any(), any(Duration.class), any()))
          .thenReturn(
              failureResponse(
                  arm.status(),
                  arm.code().messageKey(),
                  "probe " + arm.status(),
                  new Object[] {"a1"}));
      assertThatThrownBy(
              () ->
                  service.executeAndAwait(
                      "acquire", SLOT_ID, AGENT_A, INSTANCE, acquirePayload(null)))
          .as("status %s", arm.status())
          .isInstanceOf(arm.type())
          .satisfies(
              exception ->
                  assertThat(((BaseException) exception).getErrorCode()).isEqualTo(arm.code()));
    }
  }
}
