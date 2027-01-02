/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agentcore.kernel;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AppenderBase;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.common.exception.BusinessException;
import com.wxcount.ijsonrpc.JsonRpcDispatcher;
import com.wxcount.ijsonrpc.JsonRpcMessageLimits;
import com.wxcount.ijsonrpc.JsonRpcRequest;
import com.wxcount.ijsonrpc.JsonRpcResponse;
import com.wxcount.kailash.agentcore.contract.AgentMessages;
import com.wxcount.kailash.cdprelay.remote.RemoteErrors;
import com.wxcount.kailash.sdk.driver.AcquireCleanupFailure;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.InstanceHealth;
import com.wxcount.kailash.sdk.dto.PoolAction;
import com.wxcount.kailash.sdk.dto.ProbeResult;
import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.spi.SpecModule;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.AbstractSet;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class AgentOperationExecutorTest {

  private static final JsonMapper MAPPER =
      JsonMapper.builder()
          .registerSubtypes(
              TestSlotSpec.class, TestSeedSpec.class, TestSeedPayload.class, TestConnection.class)
          .build();

  @TempDir Path tempDir;

  private RecordingDriver driver;
  private FileSystemSnapshotStore snapshotStore;
  private AgentStripeExecutor stripes;
  private AgentOperationExecutor executor;
  private JsonRpcDispatcher dispatcher;
  private ExecutorService testThreads;

  @BeforeEach
  void setUp() {
    driver = new RecordingDriver();
    snapshotStore = new FileSystemSnapshotStore(tempDir, 1024 * 1024);
    stripes = new AgentStripeExecutor();
    testThreads = Executors.newCachedThreadPool();
    AgentDriverRegistry registry = new AgentDriverRegistry(List.of(driver));
    executor =
        new AgentOperationExecutor(
            catalog(),
            new DefaultAgentKernel(stripes, registry),
            new AgentSpecModules(List.of(new TestSpecModule())),
            snapshotStore,
            MAPPER,
            stripes,
            JsonRpcMessageLimits.DEFAULT_MAX_MESSAGE_BYTES);
    dispatcher = new JsonRpcDispatcher();
    executor.registerSlotHandlers(dispatcher);
  }

  @AfterEach
  void tearDown() {
    testThreads.shutdownNow();
  }

  private CompletableFuture<Object> dispatchAsync(String op, JsonRpcRequest request) {
    return CompletableFuture.supplyAsync(() -> executor.dispatchToStripe(op, request), testThreads);
  }

  @Test
  void malformedInstructionAndResultEncodingFailuresAreCovered() {
    JsonRpcResponse malformed = dispatchRaw("slot.acquire", Map.of("operationId", "op-bad"));
    assertThat(malformed).isNotNull();

    Object encoded =
        org.springframework.test.util.ReflectionTestUtils.invokeMethod(
            executor, "toRpcResponse", 9L, new AgentMessages.ResultRequest("failed", "not-json"));
    assertThat(encoded).isInstanceOf(JsonRpcResponse.class);

    String recovered =
        org.springframework.test.util.ReflectionTestUtils.invokeMethod(
            executor, "withAcquireRecovery", "{}", new AcquireResult(null, "kg_recovered"));
    assertThat(recovered).contains("acquireRecovery", "kg_recovered", "\"credentials\":null");
    String pooled =
        org.springframework.test.util.ReflectionTestUtils.invokeMethod(
            executor, "withPoolIdentity", "{}", "{\"poolResourceId\":\"pool-1\"}");
    assertThat(pooled).contains("pool-1", "\"poolGeneration\":null", "\"poolAttempt\":null");
  }

  @Test
  void rpcFailureWithoutMessageKeyUsesFallbackAndRecoveryReadsSuppressedMarker() {
    var outcome = new AgentMessages.ResultRequest("failed", "{\"message\":\"boom\"}");
    Object response =
        org.springframework.test.util.ReflectionTestUtils.invokeMethod(
            executor, "toRpcResponse", 7L, outcome);
    assertThat(response).isNotNull();

    AcquireResult recovery = new AcquireResult(null, "kg_recovered");
    RuntimeException failure = new RuntimeException("boom");
    failure.addSuppressed(new IllegalStateException("unrelated cleanup failure"));
    failure.addSuppressed(new AcquireCleanupFailure(recovery));
    AcquireResult extracted =
        org.springframework.test.util.ReflectionTestUtils.invokeMethod(
            AgentOperationExecutor.class, "acquireRecoveryOf", failure);
    assertThat(extracted).isSameAs(recovery);
  }

  @Test
  void reconcileMapsToKernelAndReturnsResult() {
    JsonRpcResponse response =
        dispatch(
            "slot.reconcile",
            "op-rec",
            "inst-1",
            "{\"category\":\"testcat\",\"slots\":[{\"slotId\":\"s-rec\",\"category\":\"testcat\","
                + "\"status\":\"ALLOCATED\"}]}");

    assertThat(driver.reconcileCalls).hasSize(1);
    InstanceHandle handle = driver.reconcileCalls.get(0).instance();
    assertThat(handle.name()).isEqualTo("inst-1");
    assertThat(handle.category()).isEqualTo("testcat");
    assertThat(driver.reconcileCalls.get(0).slots()).hasSize(1);
    assertThat(driver.reconcileCalls.get(0).slots().iterator().next().slotId()).isEqualTo("s-rec");

    var view = resultOf(response);
    assertThat(view.status()).isEqualTo("SUCCEEDED");
    JsonNode result = MAPPER.readTree(view.result());
    assertThat(result.get("missingResourceSlotIds").get(0).asString()).isEqualTo("slot-rec");
    assertThat(result.get("helperUserRestored").asBoolean()).isTrue();
  }

  @Test
  void reconcileMissingSlotsArrayFailsFast() {
    JsonRpcResponse response =
        dispatch("slot.reconcile", "op-rec-bad", "inst-1", "{\"category\":\"testcat\"}");

    JsonNode error = responseErrorOf(response);
    assertThat(error.get("httpStatus").asInt()).isEqualTo(400);
    assertThat(error.get("message").asString()).contains("slots array");
    assertThat(driver.reconcileCalls).isEmpty();
  }

  private JsonNode responseErrorOf(JsonRpcResponse response) {
    var view = resultOf(response);
    assertThat(view.status()).isEqualTo("FAILED");
    return MAPPER.readTree(view.result());
  }

  @Test
  void acquireMapsToDriverAndReportsResult() {
    JsonRpcResponse response = dispatch("slot.acquire", "op-1", "slot-1", acquirePayload());

    assertThat(driver.acquireCalls).hasSize(1);
    ShellRequest req = driver.acquireCalls.get(0);
    assertThat(req.slotId()).isEqualTo("slot-1");
    assertThat(req.resourceName()).isEqualTo("kg-place-1");
    assertThat(req.slotUsername()).isNull();
    assertThat(req.tenantId()).isNull();
    assertThat(req.credentialGroupId()).isNull();

    assertThat(req.spec().suffix()).isEqualTo("test-suffix");

    assertThat(req.instance().name()).isEqualTo("inst-1");
    assertThat(req.instance().adminCredentials().username()).isEqualTo("admin");

    assertThat(driver.provisionCalls).isEmpty();
    assertThat(driver.deprovisionCalls).isEmpty();

    var result = resultOf(response);
    assertThat(result.status()).isEqualTo("SUCCEEDED");
    JsonNode resultJson = MAPPER.readTree(result.result());
    assertThat(resultJson.get("resourceName").asString()).isEqualTo("kg-final");
    assertThat(resultJson.get("credentials").get("username").asString()).isEqualTo("slot-user");

    assertThat(executor.reconcileReport("op-1").state())
        .isEqualTo(AgentOperationExecutor.ReconcileState.COMPLETED);
    assertThat(executor.reconcileReport("op-1").outcome().status()).isEqualTo("SUCCEEDED");
  }

  @Test
  void pooledAcquireForwardsPoolFieldsAndUsesResourceIdWhenSlotIdMissing() {
    JsonRpcResponse response =
        dispatchRaw(
            "slot.acquire",
            Map.of(
                "operationId", "op-pool-acquire",
                "instanceName", "inst-1",
                "payload", pooledAcquirePayload("pool-acquire", 1L)));

    assertThat(resultOf(response).status()).isEqualTo("SUCCEEDED");
    assertThat(driver.acquireCalls).hasSize(1);
    ShellRequest request = driver.acquireCalls.getFirst();
    assertThat(request.slotId()).isEqualTo("pool-acquire");
    assertThat(request.poolResourceId()).isEqualTo("pool-acquire");
    assertThat(request.poolGeneration()).isEqualTo(4L);
    assertThat(request.poolAttempt()).isEqualTo(1L);
    assertThat(request.poolNextSchema()).isEqualTo("kp_next");
    assertThat(request.poolNextRole()).isEqualTo("kp_role");
    assertThat(request.poolNextPassword()).isEqualTo("next-secret");
    JsonNode result = MAPPER.readTree(resultOf(response).result());
    assertThat(result.get("poolResourceId").asString()).isEqualTo("pool-acquire");
    assertThat(result.get("poolGeneration").asLong()).isEqualTo(4L);
    assertThat(result.get("poolAttempt").asLong()).isEqualTo(1L);
  }

  @Test
  void pooledOperationsCarryCorrelationIdsThroughWireAndDriver() {
    String payload =
        pooledAcquirePayload("pool-log", 1L)
            .replace("{", "{\"requestId\":\"req-log\",\"agentId\":\"agent-log\",");
    JsonRpcResponse response =
        dispatchRaw(
            "slot.acquire",
            Map.of(
                "operationId", "op-log",
                "instanceName", "inst-1",
                "payload", payload));

    assertThat(resultOf(response).status()).isEqualTo("SUCCEEDED");
    ShellRequest request = driver.acquireCalls.getFirst();
    assertThat(request.requestId()).isEqualTo("req-log");
    assertThat(request.operationId()).isEqualTo("op-log");
    assertThat(request.agentId()).isEqualTo("agent-log");
  }

  @Test
  void pooledProvisionCarriesCorrelationIdsToSeedRequest() {
    String payload =
        pooledProvisionPayload("pool-seed-log", "4", "2")
            .replace("{", "{\"requestId\":\"req-seed\",\"agentId\":\"agent-log\",");

    JsonRpcResponse response = dispatch("slot.provision", "op-seed-log", "pool-seed-log", payload);

    assertThat(resultOf(response).status()).isEqualTo("SUCCEEDED");
    SeedRequest request = driver.provisionCalls.getFirst().request();
    assertThat(request.requestId()).isEqualTo("req-seed");
    assertThat(request.operationId()).isEqualTo("op-seed-log");
    assertThat(request.agentId()).isEqualTo("agent-log");
  }

  @Test
  void staleAttemptIsLoggedAsRejectionNotLockFailure() {
    dispatch(
        "slot.acquire", "op-current", "pool-stale-log", pooledAcquirePayload("pool-stale-log", 2L));
    String stalePayload =
        pooledAcquirePayload("pool-stale-log", 1L)
            .replace("{", "{\"requestId\":\"req-stale\",\"agentId\":\"agent-log\",");
    String staleGenerationPayload =
        pooledAcquirePayload("pool-stale-log", 2L)
            .replace("\"poolGeneration\":4", "\"poolGeneration\":3")
            .replace("{", "{\"requestId\":\"req-stale\",\"agentId\":\"agent-log\",");
    Logger logger = (Logger) LoggerFactory.getLogger(AgentOperationExecutor.class);
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    logger.addAppender(appender);
    try {
      JsonRpcResponse response =
          dispatch("slot.acquire", "op-stale", "pool-stale-log", stalePayload);
      assertThat(resultOf(response).status()).isEqualTo("FAILED");
      JsonRpcResponse generationResponse =
          dispatch("slot.acquire", "op-stale-generation", "pool-stale-log", staleGenerationPayload);
      assertThat(resultOf(generationResponse).status()).isEqualTo("FAILED");
      assertThat(driver.acquireCalls).hasSize(1);
    } finally {
      logger.detachAppender(appender);
      appender.stop();
    }

    assertThat(appender.list)
        .extracting(ILoggingEvent::getFormattedMessage)
        .filteredOn(message -> message.contains("reject stale pool"))
        .hasSize(2)
        .allSatisfy(
            message ->
                assertThat(message)
                    .contains("requestId=req-stale", "agentId=agent-log")
                    .containsAnyOf("operationId=op-stale,", "operationId=op-stale-generation,"))
        .noneSatisfy(message -> assertThat(message).contains("could not take the slot lock"));
  }

  @Test
  void pooledRecycleForwardsActionAndNextGeneration() {
    JsonRpcResponse response =
        dispatch(
            "slot.deprovision",
            "op-pool-recycle",
            "pool-recycle",
            pooledDeprovisionPayload("pool-recycle", 2L, "RECYCLE", true));

    assertThat(resultOf(response).status()).isEqualTo("SUCCEEDED");
    assertThat(driver.deprovisionCalls).hasSize(1);
    assertThat(driver.deprovisionPoolCalls).hasSize(1);
    ShellRequest request = driver.deprovisionCalls.getFirst();
    assertThat(request.poolAction()).isEqualTo(PoolAction.RECYCLE);
    assertThat(request.poolAttempt()).isEqualTo(2L);
    assertThat(request.poolNextSchema()).isEqualTo("kp_next");
    assertThat(request.poolNextRole()).isEqualTo("kp_role");
    assertThat(request.poolNextPassword()).isEqualTo("next-secret");
    assertThat(request.poolWorker()).isTrue();
    JsonNode result = MAPPER.readTree(resultOf(response).result());
    assertThat(result.get("poolResourceId").asString()).isEqualTo("pool-recycle");
    assertThat(result.get("poolGeneration").asLong()).isEqualTo(4L);
    assertThat(result.get("poolAttempt").asLong()).isEqualTo(2L);
  }

  @ParameterizedTest
  @ValueSource(strings = {"REVOKE", "DISCARD"})
  void pooledRevokeAndDiscardMapActionWithoutNextGeneration(String action) {
    String resourceId = "pool-" + action.toLowerCase(Locale.ROOT);
    JsonRpcResponse response =
        dispatch(
            "slot.deprovision",
            "op-" + resourceId,
            resourceId,
            pooledDeprovisionPayload(resourceId, 1L, action, false));

    assertThat(resultOf(response).status()).isEqualTo("SUCCEEDED");
    ShellRequest request = driver.deprovisionCalls.getFirst();
    assertThat(request.poolAction().name()).isEqualTo(action);
    assertThat(request.poolNextSchema()).isNull();
    assertThat(request.poolNextRole()).isNull();
    assertThat(request.poolNextPassword()).isNull();
    assertThat(request.poolWorker()).isEqualTo(!"REVOKE".equals(action));
    JsonNode result = MAPPER.readTree(resultOf(response).result());
    assertThat(result.get("poolResourceId").asString()).isEqualTo(resourceId);
    assertThat(result.get("poolGeneration").asLong()).isEqualTo(4L);
    assertThat(result.get("poolAttempt").asLong()).isEqualTo(1L);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"category\":\"testcat\",\"spec\":{\"category\":\"testcat\"},\"resourceName\":\"kp_old\",\"poolResourceId\":\"pool-bad\",\"poolGeneration\":1,\"poolAttempt\":1,\"poolNextSchema\":\"kp_next\",\"poolNextRole\":\"kp_role\",\"poolAction\":\"REVOKE\"}",
        "{\"category\":\"testcat\",\"spec\":{\"category\":\"testcat\"},\"resourceName\":\"kp_old\",\"poolResourceId\":\"pool-bad\",\"poolGeneration\":1,\"poolAttempt\":1,\"poolNextSchema\":\"kp_next\",\"poolNextRole\":\"kp_role\"}",
        "{\"category\":\"testcat\",\"resourceName\":\"kp_old\",\"poolResourceId\":\"pool-bad\",\"poolGeneration\":1,\"poolAttempt\":1,\"poolAction\":\"RECYCLE\"}",
        "{\"category\":\"testcat\",\"resourceName\":\"kp_old\",\"poolResourceId\":\"pool-bad\",\"poolGeneration\":1,\"poolAttempt\":1,\"poolAction\":\"REVOKE\",\"poolNextSchema\":\"kp_next\"}",
        "{\"category\":\"testcat\",\"resourceName\":\"kp_old\",\"poolGeneration\":1,\"poolAttempt\":1}",
        "{\"category\":\"testcat\",\"resourceName\":\"kp_old\",\"poolResourceId\":\"pool-bad\",\"poolGeneration\":1,\"poolAttempt\":1,\"poolAction\":\"REVOKE\",\"poolWorker\":\"true\"}",
        "{\"category\":\"testcat\",\"resourceName\":\"kp_old\",\"poolResourceId\":\"pool-bad\",\"poolGeneration\":1,\"poolAttempt\":1,\"poolAction\":\"UNKNOWN\"}",
        "{\"category\":\"testcat\",\"spec\":{\"category\":\"testcat\"},\"resourceName\":\"kp_old\",\"poolResourceId\":\"pool-bad\",\"poolGeneration\":\"4\",\"poolAttempt\":1,\"poolNextSchema\":\"kp_next\",\"poolNextRole\":\"kp_role\",\"poolNextPassword\":\"secret\"}",
        "{\"category\":\"testcat\",\"spec\":{\"category\":\"testcat\"},\"resourceName\":\"kp_old\",\"poolResourceId\":\"pool-bad\",\"poolGeneration\":4.5,\"poolAttempt\":1,\"poolNextSchema\":\"kp_next\",\"poolNextRole\":\"kp_role\",\"poolNextPassword\":\"secret\"}",
        "{\"category\":\"testcat\",\"spec\":{\"category\":\"testcat\"},\"resourceName\":\"kp_old\",\"poolResourceId\":\"pool-bad\",\"poolGeneration\":9223372036854775808,\"poolAttempt\":1,\"poolNextSchema\":\"kp_next\",\"poolNextRole\":\"kp_role\",\"poolNextPassword\":\"secret\"}",
        "{\"category\":\"testcat\",\"spec\":{\"category\":\"testcat\"},\"resourceName\":\"kp_old\",\"poolResourceId\":\""
            + "   \",\"poolGeneration\":4,\"poolAttempt\":1,\"poolNextSchema\":\"kp_next\",\"poolNextRole\":\"kp_role\",\"poolNextPassword\":\"secret\"}",
        "{\"category\":\"testcat\",\"spec\":{\"category\":\"testcat\"},\"resourceName\":\"kp_old\",\"poolResourceId\":\"pool-bad\",\"poolGeneration\":4,\"poolAttempt\":1,\"poolNextSchema\":\"kp_next\",\"poolNextRole\":\"kp_role\",\"poolNextPassword\":\""
            + "   \"}"
      })
  void invalidPoolFieldCombinationsFailBeforeDriver(String payload) {
    String method = payload.contains("\"spec\"") ? "slot.acquire" : "slot.deprovision";
    JsonRpcResponse response = dispatch(method, "op-pool-bad", "pool-bad", payload);

    assertThat(resultOf(response).status()).isEqualTo("FAILED");
    assertThat(MAPPER.readTree(resultOf(response).result()).get("httpStatus").asInt())
        .isEqualTo(400);
    assertThat(driver.acquireCalls).isEmpty();
    assertThat(driver.deprovisionCalls).isEmpty();
  }

  @Test
  void pooledProvisionRequiresCompleteSequence() {
    JsonRpcResponse resourceOnly =
        dispatch(
            "slot.provision",
            "op-seed-resource-only",
            "pool-seed",
            pooledProvisionPayload("pool-seed", null, null));
    JsonRpcResponse withSequence =
        dispatch(
            "slot.provision",
            "op-seed-sequence",
            "pool-seed",
            pooledProvisionPayload("pool-seed", "4", "2"));

    assertThat(resultOf(resourceOnly).status()).isEqualTo("FAILED");
    assertThat(resultOf(withSequence).status()).isEqualTo("SUCCEEDED");
    assertThat(driver.provisionCalls).hasSize(1);
    SeedRequest sequenced = driver.provisionCalls.getFirst().request();
    assertThat(sequenced.poolResourceId()).isEqualTo("pool-seed");
    assertThat(sequenced.poolGeneration()).isEqualTo(4L);
    assertThat(sequenced.poolAttempt()).isEqualTo(2L);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"category\":\"testcat\",\"seed\":{\"category\":\"testcat\"},\"resourceName\":\"kp_next\",\"slotUsername\":\"u\",\"slotPassword\":\"p\",\"connection\":{\"category\":\"testcat\"},\"poolResourceId\":\"pool-seed-bad\"}",
        "{\"category\":\"testcat\",\"seed\":{\"category\":\"testcat\"},\"resourceName\":\"kp_next\",\"slotUsername\":\"u\",\"slotPassword\":\"p\",\"connection\":{\"category\":\"testcat\"},\"poolResourceId\":\"pool-seed-bad\",\"poolGeneration\":4}",
        "{\"category\":\"testcat\",\"seed\":{\"category\":\"testcat\"},\"resourceName\":\"kp_next\",\"slotUsername\":\"u\",\"slotPassword\":\"p\",\"connection\":{\"category\":\"testcat\"},\"poolResourceId\":\"pool-seed-bad\",\"poolAttempt\":2}",
        "{\"category\":\"testcat\",\"seed\":{\"category\":\"testcat\"},\"resourceName\":\"kp_next\",\"slotUsername\":\"u\",\"slotPassword\":\"p\",\"connection\":{\"category\":\"testcat\"},\"poolResourceId\":\"pool-seed-bad\",\"poolGeneration\":4.5,\"poolAttempt\":2}",
        "{\"category\":\"testcat\",\"seed\":{\"category\":\"testcat\"},\"resourceName\":\"kp_next\",\"slotUsername\":\"u\",\"slotPassword\":\"p\",\"connection\":{\"category\":\"testcat\"},\"poolResourceId\":\"pool-seed-bad\",\"poolGeneration\":4,\"poolAttempt\":0}"
      })
  void invalidPooledProvisionSequenceFailsBeforeDriver(String payload) {
    JsonRpcResponse response = dispatch("slot.provision", "op-seed-bad", "pool-seed-bad", payload);

    assertThat(resultOf(response).status()).isEqualTo("FAILED");
    assertThat(driver.provisionCalls).isEmpty();
  }

  @Test
  void olderAttemptIsRejectedAndSameAttemptReplayIsAllowed() {
    dispatch(
        "slot.acquire",
        "op-pool-attempt-2",
        "pool-attempt",
        pooledAcquirePayload("pool-attempt", 2L));
    JsonRpcResponse stale =
        dispatch(
            "slot.deprovision",
            "op-pool-attempt-1",
            "pool-attempt",
            pooledDeprovisionPayload("pool-attempt", 1L, "REVOKE", false));

    assertThat(resultOf(stale).status()).isEqualTo("FAILED");
    assertThat(MAPPER.readTree(resultOf(stale).result()).get("message").asString())
        .contains("stale pool attempt");
    assertThat(driver.deprovisionCalls).isEmpty();

    JsonRpcResponse staleGeneration =
        dispatch(
            "slot.deprovision",
            "op-pool-old-generation",
            "pool-attempt",
            pooledDeprovisionPayload("pool-attempt", 3L, "REVOKE", false)
                .replace("\"poolGeneration\":4", "\"poolGeneration\":3"));
    assertThat(resultOf(staleGeneration).status()).isEqualTo("FAILED");
    assertThat(MAPPER.readTree(resultOf(staleGeneration).result()).get("message").asString())
        .contains("stale pool generation");
    assertThat(driver.deprovisionCalls).isEmpty();

    JsonRpcResponse replay =
        dispatch(
            "slot.acquire",
            "op-pool-attempt-2-replay",
            "pool-attempt",
            pooledAcquirePayload("pool-attempt", 2L));
    assertThat(resultOf(replay).status()).isEqualTo("SUCCEEDED");
    assertThat(driver.acquireCalls).hasSize(2);
  }

  @Test
  void pooledInstructionsSerializeByResourceIdInsteadOfJournalSlotId() throws Exception {
    String resourceId = "pool-serialization";
    String journalSlotId = "journal-slot";
    for (int i = 0; i < 100; i++) {
      String candidate = "journal-slot-" + i;
      if (AgentStripeExecutor.stripeIndexOf(candidate)
          != AgentStripeExecutor.stripeIndexOf(resourceId)) {
        journalSlotId = candidate;
        break;
      }
    }
    assertThat(AgentStripeExecutor.stripeIndexOf(journalSlotId))
        .isNotEqualTo(AgentStripeExecutor.stripeIndexOf(resourceId));
    CountDownLatch release = new CountDownLatch(1);
    driver.acquireBlocker = release;
    String payloadResourceId = resourceId;
    CompletableFuture<Object> first =
        dispatchAsync(
            "ACQUIRE",
            JsonRpcRequest.call(
                "slot.acquire",
                Map.of(
                    "operationId",
                    "op-pool-lock-1",
                    "slotId",
                    journalSlotId,
                    "instanceName",
                    "inst-1",
                    "payload",
                    pooledAcquirePayload(payloadResourceId, 1L)),
                70L));
    assertThat(driver.acquireStarted.await(5, TimeUnit.SECONDS)).isTrue();
    CountDownLatch secondWaitingForLock = new CountDownLatch(1);
    Logger stripeLogger = (Logger) LoggerFactory.getLogger(AgentStripeExecutor.class);
    AppenderBase<ILoggingEvent> waitingAppender =
        new AppenderBase<>() {
          @Override
          protected void append(ILoggingEvent event) {
            if (event.getFormattedMessage().contains("waiting for lock, key=" + resourceId)) {
              secondWaitingForLock.countDown();
            }
          }
        };
    waitingAppender.start();
    stripeLogger.addAppender(waitingAppender);
    CompletableFuture<Object> second;
    try {
      second =
          dispatchAsync(
              "DEPROVISION",
              JsonRpcRequest.call(
                  "slot.deprovision",
                  Map.of(
                      "operationId",
                      "op-pool-lock-2",
                      "slotId",
                      journalSlotId + "-other",
                      "instanceName",
                      "inst-1",
                      "payload",
                      pooledDeprovisionPayload(payloadResourceId, 2L, "REVOKE", false)),
                  71L));
      assertThat(secondWaitingForLock.await(5, TimeUnit.SECONDS)).as("第二条指令已进入资源锁等待路径").isTrue();
      assertThat(driver.deprovisionCalls).isEmpty();
    } finally {
      stripeLogger.detachAppender(waitingAppender);
      waitingAppender.stop();
    }

    release.countDown();
    first.get(5, TimeUnit.SECONDS);
    second.get(5, TimeUnit.SECONDS);
    assertThat(driver.deprovisionCalls).hasSize(1);
  }

  @Test
  void pooledProvisionAndRecycleSerializeBySameResourceLock() throws Exception {
    String resourceId = "pool-seed-lock";
    CountDownLatch release = new CountDownLatch(1);
    driver.provisionBlocker = release;
    CompletableFuture<Object> seed =
        dispatchAsync(
            "PROVISION",
            JsonRpcRequest.call(
                "slot.provision",
                Map.of(
                    "operationId", "op-seed-lock",
                    "slotId", "journal-seed",
                    "instanceName", "inst-1",
                    "payload", pooledProvisionPayload(resourceId, "4", "2")),
                72L));
    assertThat(driver.provisionStarted.await(5, TimeUnit.SECONDS)).isTrue();

    CountDownLatch recycleWaiting = new CountDownLatch(1);
    Logger stripeLogger = (Logger) LoggerFactory.getLogger(AgentStripeExecutor.class);
    AppenderBase<ILoggingEvent> appender =
        new AppenderBase<>() {
          @Override
          protected void append(ILoggingEvent event) {
            if (event.getFormattedMessage().contains("waiting for lock, key=" + resourceId)) {
              recycleWaiting.countDown();
            }
          }
        };
    appender.start();
    stripeLogger.addAppender(appender);
    CompletableFuture<Object> recycle;
    try {
      recycle =
          dispatchAsync(
              "DEPROVISION",
              JsonRpcRequest.call(
                  "slot.deprovision",
                  Map.of(
                      "operationId", "op-recycle-lock",
                      "slotId", "journal-recycle",
                      "instanceName", "inst-1",
                      "payload", pooledDeprovisionPayload(resourceId, 3L, "RECYCLE", true)),
                  73L));
      assertThat(recycleWaiting.await(5, TimeUnit.SECONDS)).isTrue();
      assertThat(driver.deprovisionCalls).isEmpty();
    } finally {
      stripeLogger.detachAppender(appender);
      appender.stop();
    }

    release.countDown();
    seed.get(5, TimeUnit.SECONDS);
    recycle.get(5, TimeUnit.SECONDS);
    assertThat(driver.provisionCalls).hasSize(1);
    assertThat(driver.deprovisionCalls).hasSize(1);
  }

  @Test
  void olderPooledProvisionAttemptIsRejected() {
    dispatch(
        "slot.acquire",
        "op-seed-attempt-2",
        "pool-seed-attempt",
        pooledAcquirePayload("pool-seed-attempt", 2L));
    JsonRpcResponse stale =
        dispatch(
            "slot.provision",
            "op-seed-attempt-1",
            "pool-seed-attempt",
            pooledProvisionPayload("pool-seed-attempt", "4", "1"));

    assertThat(resultOf(stale).status()).isEqualTo("FAILED");
    assertThat(MAPPER.readTree(resultOf(stale).result()).get("message").asString())
        .contains("stale pool attempt");
    assertThat(driver.provisionCalls).isEmpty();
  }

  @Test
  void pooledSecondInstructionActuallyTimesOutOnResourceLock() throws Exception {
    String resourceId = "pool-lock-timeout";
    CountDownLatch release = new CountDownLatch(1);
    driver.acquireBlocker = release;
    CompletableFuture<Object> first =
        dispatchAsync(
            "ACQUIRE",
            JsonRpcRequest.call(
                "slot.acquire",
                Map.of(
                    "operationId", "op-pool-timeout-1",
                    "slotId", "journal-timeout-1",
                    "instanceName", "inst-1",
                    "payload", pooledAcquirePayload(resourceId, 1L)),
                80L));
    assertThat(driver.acquireStarted.await(5, TimeUnit.SECONDS)).isTrue();
    CountDownLatch lockFailureObserved = new CountDownLatch(1);
    stripes.onLockFailure(
        key -> {
          if (resourceId.equals(key)) {
            lockFailureObserved.countDown();
          }
        });
    CompletableFuture<Object> second =
        dispatchAsync(
            "DEPROVISION",
            JsonRpcRequest.call(
                "slot.deprovision",
                Map.of(
                    "operationId", "op-pool-timeout-2",
                    "slotId", "journal-timeout-2",
                    "instanceName", "inst-1",
                    "payload", pooledDeprovisionPayload(resourceId, 2L, "REVOKE", false)),
                81L));

    assertThat(
            lockFailureObserved.await(AgentStripeExecutor.LOCK_WAIT_SECONDS + 5, TimeUnit.SECONDS))
        .as("第二条指令必须实际尝试 tryLock 并阻塞到失败")
        .isTrue();
    assertThat(driver.deprovisionCalls).isEmpty();
    release.countDown();
    first.get(5, TimeUnit.SECONDS);
    Object response = second.get(5, TimeUnit.SECONDS);
    assertThat(resultOf((JsonRpcResponse) response).status()).isEqualTo("FAILED");
    assertThat(
            MAPPER
                .readTree(resultOf((JsonRpcResponse) response).result())
                .get("message")
                .asString())
        .contains("slot busy on agent");
  }

  private static String pooledProvisionPayload(
      String resourceId, String generationJson, String attemptJson) {
    return "{\"category\":\"testcat\",\"seed\":{\"category\":\"testcat\"},"
        + "\"resourceName\":\"kp_next\",\"slotUsername\":\"u\",\"slotPassword\":\"p\","
        + "\"connection\":{\"category\":\"testcat\"},\"poolResourceId\":\""
        + resourceId
        + "\""
        + (generationJson == null ? "" : ",\"poolGeneration\":" + generationJson)
        + (attemptJson == null ? "" : ",\"poolAttempt\":" + attemptJson)
        + "}";
  }

  private static String pooledAcquirePayload(String resourceId, long attempt) {
    return "{\"category\":\"testcat\",\"spec\":{\"category\":\"testcat\"},"
        + "\"resourceName\":\"kp_old\",\"poolResourceId\":\""
        + resourceId
        + "\",\"poolGeneration\":4,\"poolAttempt\":"
        + attempt
        + ",\"poolNextSchema\":\"kp_next\",\"poolNextRole\":\"kp_role\","
        + "\"poolNextPassword\":\"next-secret\"}";
  }

  private static String pooledDeprovisionPayload(
      String resourceId, long attempt, String action, boolean withNext) {
    return "{\"category\":\"testcat\",\"resourceName\":\"kp_old\",\"slotUsername\":\"kp_role\","
        + "\"poolResourceId\":\""
        + resourceId
        + "\",\"poolGeneration\":4,\"poolAttempt\":"
        + attempt
        + ",\"poolAction\":\""
        + action
        + "\""
        + (withNext
            ? ",\"poolNextSchema\":\"kp_next\",\"poolNextRole\":\"kp_role\","
                + "\"poolNextPassword\":\"next-secret\""
            : "")
        + ",\"poolWorker\":"
        + !"REVOKE".equals(action)
        + "}";
  }

  @Test
  void acquireAndDeprovisionRestoreCredentialGroupIdFromPayload() {
    dispatch(
        "slot.acquire",
        "op-group-acq",
        "slot-group-acq",
        """
        {"category":"testcat","spec":{"category":"testcat"},"resourceName":"kg-place-group","credentialGroupId":31}
        """);
    dispatch(
        "slot.deprovision",
        "op-group-dep",
        "slot-group-acq",
        """
        {"category":"testcat","resourceName":"kg-final-group","slotUsername":"slot-user","credentialGroupId":31}
        """);

    assertThat(driver.acquireCalls).hasSize(1);
    assertThat(driver.acquireCalls.get(0).credentialGroupId()).isEqualTo(31L);
    assertThat(driver.deprovisionCalls).hasSize(1);
    assertThat(driver.deprovisionCalls.get(0).credentialGroupId()).isEqualTo(31L);
  }

  @Test
  void explicitNullCredentialGroupIdRestoresAsNullForAcquireAndDeprovision() {
    dispatch(
        "slot.acquire",
        "op-null-group-acq",
        "slot-null-group",
        """
        {"category":"testcat","spec":{"category":"testcat"},"resourceName":"kg-place-null-group","credentialGroupId":null}
        """);
    dispatch(
        "slot.deprovision",
        "op-null-group-dep",
        "slot-null-group",
        """
        {"category":"testcat","resourceName":"kg-final-null-group","slotUsername":"slot-user","credentialGroupId":null}
        """);

    assertThat(driver.acquireCalls).hasSize(1);
    assertThat(driver.acquireCalls.get(0).credentialGroupId()).isNull();
    assertThat(driver.deprovisionCalls).hasSize(1);
    assertThat(driver.deprovisionCalls.get(0).credentialGroupId()).isNull();
  }

  @ParameterizedTest
  @ValueSource(strings = {"\"31\"", "1.5", "true"})
  void invalidCredentialGroupIdReturns400BeforeDriverCalls(String invalidJson) {
    JsonRpcResponse acquire =
        dispatch(
            "slot.acquire",
            "op-invalid-group-acq",
            "slot-invalid-group",
            "{\"category\":\"testcat\",\"spec\":{\"category\":\"testcat\"},"
                + "\"resourceName\":\"kg-place-invalid-group\",\"credentialGroupId\":"
                + invalidJson
                + "}");
    JsonRpcResponse deprovision =
        dispatch(
            "slot.deprovision",
            "op-invalid-group-dep",
            "slot-invalid-group",
            "{\"category\":\"testcat\",\"resourceName\":\"kg-final-invalid-group\","
                + "\"slotUsername\":\"slot-user\",\"credentialGroupId\":"
                + invalidJson
                + "}");

    for (JsonRpcResponse response : List.of(acquire, deprovision)) {
      var result = resultOf(response);
      assertThat(result.status()).isEqualTo("FAILED");
      JsonNode error = MAPPER.readTree(result.result());
      assertThat(error.get("httpStatus").asInt()).isEqualTo(400);
      assertThat(error.get("message").asString()).contains("credentialGroupId");
    }
    assertThat(driver.acquireCalls).isEmpty();
    assertThat(driver.deprovisionCalls).isEmpty();
  }

  @Test
  void acquireAndDeprovisionForwardTenantIdFromPayload() {
    dispatch(
        "slot.acquire",
        "op-tenant-acq",
        "slot-t1",
        """
        {"category":"testcat","spec":{"category":"testcat"},"resourceName":"kg-place-t1","tenantId":"tenant-x"}
        """);
    assertThat(driver.provisionCalls).isEmpty();
    dispatch(
        "slot.provision",
        "op-tenant-seed",
        "slot-t1",
        """
        {"category":"testcat","seed":{"category":"testcat"},"resourceName":"kg-final",
         "slotUsername":"slot-user","slotPassword":"slot-pass","connection":{"category":"testcat"},"tenantId":"tenant-x"}
        """);
    dispatch(
        "slot.deprovision",
        "op-tenant-dep",
        "slot-t1",
        """
        {"category":"testcat","resourceName":"kg-final","slotUsername":"slot-user","tenantId":"tenant-x"}
        """);

    assertThat(driver.acquireCalls).hasSize(1);
    assertThat(driver.acquireCalls.get(0).tenantId()).isEqualTo("tenant-x");
    assertThat(driver.provisionCalls).hasSize(1);
    assertThat(driver.provisionCalls.get(0).request().tenantId()).isEqualTo("tenant-x");
    assertThat(driver.deprovisionCalls).hasSize(1);
    assertThat(driver.deprovisionCalls.get(0).tenantId()).isEqualTo("tenant-x");
  }

  @Test
  void bareAcquireDoesNotTranslateSeedPayload() {
    BusinessException translationFailure =
        new BusinessException(SlotErrorCode.SLOT_TTL_EXPIRED, "seed translation boom");
    executor =
        new AgentOperationExecutor(
            catalog(),
            new DefaultAgentKernel(stripes, new AgentDriverRegistry(List.of(driver))),
            new AgentSpecModules(
                List.of(
                    new TestSpecModule() {
                      @Override
                      public SeedPayload toSeedPayload(SlotSpec spec) {
                        throw translationFailure;
                      }
                    })),
            snapshotStore,
            MAPPER,
            stripes,
            JsonRpcMessageLimits.DEFAULT_MAX_MESSAGE_BYTES);
    dispatcher = new JsonRpcDispatcher();
    executor.registerSlotHandlers(dispatcher);

    JsonRpcResponse response =
        dispatch("slot.acquire", "op-bare-acquire", "slot-bare-acquire", acquirePayload());

    assertThat(resultOf(response).status()).isEqualTo("SUCCEEDED");
    assertThat(driver.acquireCalls).hasSize(1);
    assertThat(driver.provisionCalls).isEmpty();
    assertThat(driver.deprovisionCalls).isEmpty();
  }

  @Test
  void serializationFailureWithNullCredentialsCleansResourceWithoutUsername() {
    RuntimeException serializationFailure =
        new RuntimeException("acquire result serialization boom");
    driver.acquireReturnsNullCredentials = true;
    JsonMapper failingMapper =
        new JsonMapper(
            JsonMapper.builder()
                .registerSubtypes(
                    TestSlotSpec.class,
                    TestSeedSpec.class,
                    TestSeedPayload.class,
                    TestConnection.class)) {
          @Override
          public String writeValueAsString(Object value) {
            if (value instanceof AcquireResult) {
              throw serializationFailure;
            }
            return super.writeValueAsString(value);
          }
        };
    executor =
        new AgentOperationExecutor(
            catalog(),
            new DefaultAgentKernel(stripes, new AgentDriverRegistry(List.of(driver))),
            new AgentSpecModules(List.of(new TestSpecModule())),
            snapshotStore,
            failingMapper,
            stripes,
            JsonRpcMessageLimits.DEFAULT_MAX_MESSAGE_BYTES);
    dispatcher = new JsonRpcDispatcher();
    executor.registerSlotHandlers(dispatcher);

    JsonRpcResponse response =
        dispatch("slot.acquire", "op-no-cred-fail", "slot-no-cred-fail", acquirePayload());

    assertThat(resultOf(response).status()).isEqualTo("FAILED");
    assertThat(driver.deprovisionCalls).hasSize(1);
    ShellRequest cleanup = driver.deprovisionCalls.get(0);
    assertThat(cleanup.resourceName()).isEqualTo("kg-final");
    assertThat(cleanup.slotUsername()).isNull();
    assertThat(serializationFailure.getSuppressed()).isEmpty();
  }

  @Test
  void acquireWithSnapshotUsesLocalStore() throws Exception {
    byte[] stored = "{\"snapshot\":\"payload\"}".getBytes(StandardCharsets.UTF_8);
    snapshotStore.save("ref-1", stored);

    JsonRpcResponse response =
        dispatch(
            "slot.acquire",
            "op-2",
            "slot-2",
            """
            {"category":"testcat","spec":{"category":"testcat"},"resourceName":"kg-place-1",
             "snapshotRef":"ref-1","seed":{"category":"testcat"}}\
            """);

    assertThat(driver.acquireWithSnapshotCalls).hasSize(1);
    assertThat(driver.acquireWithSnapshotCalls.get(0).snapshotRef()).isEqualTo("ref-1");

    assertThat(driver.acquireWithSnapshotCalls.get(0).payload())
        .isInstanceOf(TestSeedPayload.class);

    assertThat(snapshotStore.load("ref-1")).isEqualTo(stored);

    assertThat(driver.acquireCalls).isEmpty();
    assertThat(driver.provisionCalls).isEmpty();
    assertThat(driver.deprovisionCalls).isEmpty();
    assertThat(resultOf(response).status()).isEqualTo("SUCCEEDED");
  }

  @Test
  void sameCleanupAndSerializationExceptionDoesNotReplaceOriginalFailure() {
    RuntimeException sharedFailure = new RuntimeException("shared boom");
    driver.deprovisionFailure = sharedFailure;
    JsonMapper failingMapper =
        new JsonMapper(
            JsonMapper.builder()
                .registerSubtypes(
                    TestSlotSpec.class,
                    TestSeedSpec.class,
                    TestSeedPayload.class,
                    TestConnection.class)) {
          @Override
          public String writeValueAsString(Object value) {
            if (value instanceof AcquireResult) {
              throw sharedFailure;
            }
            return super.writeValueAsString(value);
          }
        };
    executor =
        new AgentOperationExecutor(
            catalog(),
            new DefaultAgentKernel(stripes, new AgentDriverRegistry(List.of(driver))),
            new AgentSpecModules(List.of(new TestSpecModule())),
            snapshotStore,
            failingMapper,
            stripes,
            JsonRpcMessageLimits.DEFAULT_MAX_MESSAGE_BYTES);
    dispatcher = new JsonRpcDispatcher();
    executor.registerSlotHandlers(dispatcher);

    JsonRpcResponse response =
        dispatch("slot.acquire", "op-shared-fail", "slot-shared-fail", acquirePayload());

    assertThat(resultOf(response).status()).isEqualTo("FAILED");
    assertThat(MAPPER.readTree(resultOf(response).result()).get("message").asString())
        .isEqualTo(RemoteErrors.fromException(sharedFailure).message());
    assertThat(driver.deprovisionCalls).hasSize(1);
    assertThat(sharedFailure.getSuppressed()).isEmpty();
  }

  @Test
  void snapshotAcquireFailureDoesNotDeprovision() {
    BusinessException snapshotFailure =
        new BusinessException(SlotErrorCode.SLOT_TTL_EXPIRED, "snapshot boom");
    driver.acquireWithSnapshotFailure = snapshotFailure;

    JsonRpcResponse response =
        dispatch(
            "slot.acquire",
            "op-snapshot-fail",
            "slot-snapshot-fail",
            """
            {"category":"testcat","spec":{"category":"testcat"},"resourceName":"kg-place-1",
             "snapshotRef":"ref-1","seed":{"category":"testcat"}}\
            """);

    assertThat(resultOf(response).status()).isEqualTo("FAILED");
    assertThat(MAPPER.readTree(resultOf(response).result()).get("message").asString())
        .isEqualTo(RemoteErrors.fromException(snapshotFailure).message());
    assertThat(driver.acquireCalls).isEmpty();
    assertThat(driver.provisionCalls).isEmpty();
    assertThat(driver.deprovisionCalls).isEmpty();
  }

  @Test
  void snapshotAcquireCleanupFailureReturnsRecoveryWithoutExtraDeprovision() {
    BusinessException snapshotFailure =
        new BusinessException(SlotErrorCode.SLOT_TTL_EXPIRED, "snapshot cleanup boom");
    AcquireResult out =
        new AcquireResult(new SlotCredentials("slot-user", "slot-pass", null), "kg-final");
    snapshotFailure.addSuppressed(new AcquireCleanupFailure(out));
    driver.acquireWithSnapshotFailure = snapshotFailure;

    JsonRpcResponse response =
        dispatch(
            "slot.acquire",
            "op-snapshot-cleanup-fail",
            "slot-snapshot-cleanup-fail",
            """
            {"category":"testcat","spec":{"category":"testcat"},"resourceName":"kg-place-1",
             "snapshotRef":"ref-1","seed":{"category":"testcat"}}\
            """);

    JsonNode error = responseErrorOf(response);
    assertThat(error.get("message").asString())
        .isEqualTo(RemoteErrors.fromException(snapshotFailure).message());
    JsonNode recovery = error.get("acquireRecovery");
    assertThat(recovery).isNotNull();
    assertThat(recovery.path("resourceName").asString()).isEqualTo("kg-final");
    assertThat(recovery.path("credentials").path("username").asString()).isEqualTo("slot-user");
    assertThat(recovery.path("credentials").path("password").asString()).isEqualTo("slot-pass");
    assertThat(driver.acquireCalls).isEmpty();
    assertThat(driver.provisionCalls).isEmpty();
    assertThat(driver.deprovisionCalls).isEmpty();
  }

  @Test
  void bareAcquireWithEmptyContentDoesNotProvisionOrDeprovision() {
    executor =
        new AgentOperationExecutor(
            catalog(),
            new DefaultAgentKernel(stripes, new AgentDriverRegistry(List.of(driver))),
            new AgentSpecModules(
                List.of(
                    new TestSpecModule() {
                      @Override
                      public SeedPayload toSeedPayload(SlotSpec spec) {
                        return null;
                      }
                    })),
            snapshotStore,
            MAPPER,
            stripes,
            JsonRpcMessageLimits.DEFAULT_MAX_MESSAGE_BYTES);
    dispatcher = new JsonRpcDispatcher();
    executor.registerSlotHandlers(dispatcher);

    JsonRpcResponse response =
        dispatch("slot.acquire", "op-empty-seed", "slot-empty-seed", acquirePayload());

    assertThat(resultOf(response).status()).isEqualTo("SUCCEEDED");
    assertThat(driver.acquireCalls).hasSize(1);
    assertThat(driver.provisionCalls).isEmpty();
    assertThat(driver.deprovisionCalls).isEmpty();
  }

  @Test
  void acquireSerializationFailureDeprovisionsResourceAndReportsOriginalFailure() {
    RuntimeException serializationFailure =
        new RuntimeException("acquire result serialization boom");
    JsonMapper failingMapper =
        new JsonMapper(
            JsonMapper.builder()
                .registerSubtypes(
                    TestSlotSpec.class,
                    TestSeedSpec.class,
                    TestSeedPayload.class,
                    TestConnection.class)) {
          @Override
          public String writeValueAsString(Object value) {
            if (value instanceof AcquireResult) {
              throw serializationFailure;
            }
            return super.writeValueAsString(value);
          }
        };
    executor =
        new AgentOperationExecutor(
            catalog(),
            new DefaultAgentKernel(stripes, new AgentDriverRegistry(List.of(driver))),
            new AgentSpecModules(List.of(new TestSpecModule())),
            snapshotStore,
            failingMapper,
            stripes,
            JsonRpcMessageLimits.DEFAULT_MAX_MESSAGE_BYTES);
    dispatcher = new JsonRpcDispatcher();
    executor.registerSlotHandlers(dispatcher);

    JsonRpcResponse response =
        dispatch(
            "slot.acquire",
            "op-serialize-fail",
            "slot-serialize-fail",
            """
            {"category":"testcat","spec":{"category":"testcat"},"resourceName":"kg-placeholder",
             "tenantId":"tenant-serialize"}\
            """);

    JsonNode error = responseErrorOf(response);
    RemoteErrors.ErrorPayload expected = RemoteErrors.fromException(serializationFailure);
    assertThat(error.get("httpStatus").asInt()).isEqualTo(expected.httpStatus());
    assertThat(error.get("messageKey").asString()).isEqualTo(expected.messageKey());
    assertThat(error.get("message").asString()).isEqualTo(expected.message());
    assertThat(driver.acquireCalls).hasSize(1);
    assertThat(driver.provisionCalls).isEmpty();
    assertThat(driver.deprovisionCalls).hasSize(1);
    ShellRequest cleanup = driver.deprovisionCalls.get(0);
    assertThat(cleanup.slotId()).isEqualTo("slot-serialize-fail");
    assertThat(cleanup.resourceName()).isEqualTo("kg-final");
    assertThat(cleanup.slotUsername()).isEqualTo("slot-user");
    assertThat(cleanup.tenantId()).isEqualTo("tenant-serialize");
    assertThat(cleanup.instance().name()).isEqualTo("inst-1");
    assertThat(cleanup.spec().suffix()).isEqualTo("test-suffix");
    assertThat(cleanup.consumerSpec()).isSameAs(driver.acquireCalls.get(0).consumerSpec());
    assertThat(serializationFailure.getSuppressed()).isEmpty();
    assertThat(executor.reconcileReport("op-serialize-fail").state())
        .isEqualTo(AgentOperationExecutor.ReconcileState.COMPLETED);
    assertThat(executor.reconcileReport("op-serialize-fail").outcome().status())
        .isEqualTo("FAILED");
  }

  @Test
  void serializationFailureCleanupFailureIsSuppressed() {
    RuntimeException serializationFailure =
        new RuntimeException("acquire result serialization boom");
    RuntimeException cleanupFailure = new RuntimeException("serialization cleanup boom");
    driver.deprovisionFailure = cleanupFailure;
    JsonMapper failingMapper =
        new JsonMapper(
            JsonMapper.builder()
                .registerSubtypes(
                    TestSlotSpec.class,
                    TestSeedSpec.class,
                    TestSeedPayload.class,
                    TestConnection.class)) {
          @Override
          public String writeValueAsString(Object value) {
            if (value instanceof AcquireResult) {
              throw serializationFailure;
            }
            return super.writeValueAsString(value);
          }
        };
    executor =
        new AgentOperationExecutor(
            catalog(),
            new DefaultAgentKernel(stripes, new AgentDriverRegistry(List.of(driver))),
            new AgentSpecModules(List.of(new TestSpecModule())),
            snapshotStore,
            failingMapper,
            stripes,
            JsonRpcMessageLimits.DEFAULT_MAX_MESSAGE_BYTES);
    dispatcher = new JsonRpcDispatcher();
    executor.registerSlotHandlers(dispatcher);

    JsonRpcResponse response =
        dispatch(
            "slot.acquire",
            "op-serialize-cleanup-fail",
            "slot-serialize-cleanup",
            acquirePayload());

    JsonNode error = responseErrorOf(response);
    assertThat(error.get("message").asString())
        .isEqualTo(RemoteErrors.fromException(serializationFailure).message());
    assertThat(driver.deprovisionCalls).hasSize(1);
    assertThat(serializationFailure.getSuppressed()).containsExactly(cleanupFailure);
    JsonNode recovery = error.get("acquireRecovery");
    assertThat(recovery).isNotNull();
    assertThat(recovery.path("resourceName").asString()).isEqualTo("kg-final");
    assertThat(recovery.path("credentials").path("username").asString()).isEqualTo("slot-user");
  }

  @Test
  void acquireCompactionSerializationFailureDeprovisionsResource() {
    RuntimeException serializationFailure = new RuntimeException("notify serialization boom");
    JsonMapper failingMapper =
        new JsonMapper(
            JsonMapper.builder()
                .registerSubtypes(
                    TestSlotSpec.class,
                    TestSeedSpec.class,
                    TestSeedPayload.class,
                    TestConnection.class)) {
          @Override
          public String writeValueAsString(Object value) {
            if (value instanceof JsonRpcRequest request
                && "agent.results".equals(request.method())) {
              throw serializationFailure;
            }
            return super.writeValueAsString(value);
          }
        };
    executor =
        new AgentOperationExecutor(
            catalog(),
            new DefaultAgentKernel(stripes, new AgentDriverRegistry(List.of(driver))),
            new AgentSpecModules(List.of(new TestSpecModule())),
            snapshotStore,
            failingMapper,
            stripes,
            256);
    dispatcher = new JsonRpcDispatcher();
    executor.registerSlotHandlers(dispatcher);

    JsonRpcResponse response =
        dispatch(
            "slot.acquire",
            "op-compact-serialize-fail",
            "slot-compact-serialize",
            acquirePayload());

    JsonNode error = responseErrorOf(response);
    assertThat(error.get("message").asString())
        .isEqualTo(RemoteErrors.fromException(serializationFailure).message());
    assertThat(driver.acquireCalls).hasSize(1);
    assertThat(driver.provisionCalls).isEmpty();
    assertThat(driver.deprovisionCalls).hasSize(1);
    assertThat(driver.deprovisionCalls.get(0).resourceName()).isEqualTo("kg-final");
    assertThat(driver.deprovisionCalls.get(0).slotUsername()).isEqualTo("slot-user");
    assertThat(serializationFailure.getSuppressed()).isEmpty();
  }

  @Test
  void acquireCompactionSerializationCleanupFailureIsSuppressed() {
    RuntimeException serializationFailure = new RuntimeException("notify serialization boom");
    RuntimeException cleanupFailure = new RuntimeException("compaction cleanup boom");
    driver.deprovisionFailure = cleanupFailure;
    JsonMapper failingMapper =
        new JsonMapper(
            JsonMapper.builder()
                .registerSubtypes(
                    TestSlotSpec.class,
                    TestSeedSpec.class,
                    TestSeedPayload.class,
                    TestConnection.class)) {
          @Override
          public String writeValueAsString(Object value) {
            if (value instanceof JsonRpcRequest request
                && "agent.results".equals(request.method())) {
              throw serializationFailure;
            }
            return super.writeValueAsString(value);
          }
        };
    executor =
        new AgentOperationExecutor(
            catalog(),
            new DefaultAgentKernel(stripes, new AgentDriverRegistry(List.of(driver))),
            new AgentSpecModules(List.of(new TestSpecModule())),
            snapshotStore,
            failingMapper,
            stripes,
            256);
    dispatcher = new JsonRpcDispatcher();
    executor.registerSlotHandlers(dispatcher);

    JsonRpcResponse response =
        dispatch(
            "slot.acquire", "op-compact-cleanup-fail", "slot-compact-cleanup", acquirePayload());

    JsonNode error = responseErrorOf(response);
    assertThat(error.get("message").asString())
        .isEqualTo(RemoteErrors.fromException(serializationFailure).message());
    assertThat(driver.deprovisionCalls).hasSize(1);
    assertThat(serializationFailure.getSuppressed()).containsExactly(cleanupFailure);
    JsonNode recovery = error.get("acquireRecovery");
    assertThat(recovery).isNotNull();
    assertThat(recovery.path("resourceName").asString()).isEqualTo("kg-final");
    assertThat(recovery.path("credentials").path("username").asString()).isEqualTo("slot-user");
  }

  @Test
  void oversizedAcquireResultDeprovisionsAcquiredResource() {
    executor =
        new AgentOperationExecutor(
            catalog(),
            new DefaultAgentKernel(stripes, new AgentDriverRegistry(List.of(driver))),
            new AgentSpecModules(List.of(new TestSpecModule())),
            snapshotStore,
            MAPPER,
            stripes,
            256);
    dispatcher = new JsonRpcDispatcher();
    executor.registerSlotHandlers(dispatcher);

    JsonRpcResponse response =
        dispatch(
            "slot.acquire",
            "op-acquire-large",
            "slot-acquire-large",
            """
            {"category":"testcat","spec":{"category":"testcat"},"resourceName":"kg-placeholder",
             "tenantId":"tenant-large","credentialGroupId":31}\
            """);

    JsonNode error = responseErrorOf(response);
    assertThat(error.get("httpStatus").asInt()).isEqualTo(502);
    assertThat(error.get("messageKey").asString()).isEqualTo("kailash.agent.response_too_large");
    assertThat(driver.acquireCalls).hasSize(1);
    assertThat(driver.provisionCalls).isEmpty();
    assertThat(driver.deprovisionCalls).hasSize(1);
    ShellRequest cleanup = driver.deprovisionCalls.get(0);
    assertThat(cleanup.slotId()).isEqualTo("slot-acquire-large");
    assertThat(cleanup.resourceName()).isEqualTo("kg-final");
    assertThat(cleanup.slotUsername()).isEqualTo("slot-user");
    assertThat(cleanup.credentialGroupId()).isEqualTo(31L);
    assertThat(cleanup.tenantId()).isEqualTo("tenant-large");
    assertThat(cleanup.instance().name()).isEqualTo("inst-1");
    assertThat(cleanup.spec().suffix()).isEqualTo("test-suffix");
    assertThat(cleanup.consumerSpec()).isSameAs(driver.acquireCalls.get(0).consumerSpec());
    assertThat(executor.reconcileReport("op-acquire-large").state())
        .isEqualTo(AgentOperationExecutor.ReconcileState.COMPLETED);
    assertThat(executor.reconcileReport("op-acquire-large").outcome().status()).isEqualTo("FAILED");
  }

  @Test
  void oversizedAcquireCleanupFailureDoesNotReplaceOriginal502() {
    RuntimeException cleanupFailure = new RuntimeException("oversized acquire cleanup boom");
    driver.deprovisionFailure = cleanupFailure;
    executor =
        new AgentOperationExecutor(
            catalog(),
            new DefaultAgentKernel(stripes, new AgentDriverRegistry(List.of(driver))),
            new AgentSpecModules(List.of(new TestSpecModule())),
            snapshotStore,
            MAPPER,
            stripes,
            256);
    dispatcher = new JsonRpcDispatcher();
    executor.registerSlotHandlers(dispatcher);
    Logger logger = (Logger) LoggerFactory.getLogger(AgentOperationExecutor.class);
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    logger.addAppender(appender);

    try {
      JsonRpcResponse response =
          dispatch(
              "slot.acquire",
              "op-acquire-large-cleanup",
              "slot-acquire-large-cleanup",
              acquirePayload());

      JsonNode error = responseErrorOf(response);
      assertThat(error.get("httpStatus").asInt()).isEqualTo(502);
      assertThat(error.get("messageKey").asString()).isEqualTo("kailash.agent.response_too_large");
      JsonNode recovery = error.get("acquireRecovery");
      assertThat(recovery).isNotNull();
      assertThat(recovery.path("resourceName").asString()).isEqualTo("kg-final");
      assertThat(recovery.path("credentials").path("username").asString()).isEqualTo("slot-user");
      assertThat(driver.deprovisionCalls).hasSize(1);
      assertThat(
              appender.list.stream()
                  .filter(event -> event.getLevel() == Level.ERROR)
                  .map(ILoggingEvent::getFormattedMessage)
                  .filter(message -> message.contains("acquire cleanup failed"))
                  .filter(message -> message.contains("slot-acquire-large-cleanup"))
                  .filter(message -> message.contains("kg-final")))
          .hasSize(1);
      assertThat(
              appender.list.stream()
                  .filter(event -> event.getLevel() == Level.ERROR)
                  .filter(event -> event.getFormattedMessage().contains("acquire cleanup failed"))
                  .map(ILoggingEvent::getThrowableProxy)
                  .filter(Objects::nonNull)
                  .map(proxy -> proxy.getClassName() + ": " + proxy.getMessage()))
          .contains(cleanupFailure.getClass().getName() + ": " + cleanupFailure.getMessage());
    } finally {
      logger.detachAppender(appender);
      appender.stop();
    }
  }

  @Test
  void snapshotMapsToDriverAndReportsRef() {
    JsonRpcResponse response = dispatch("slot.snapshot", "op-3", "slot-3", shellPayload());

    assertThat(driver.snapshotCalls).hasSize(1);
    assertThat(driver.snapshotCalls.get(0).slotUsername()).isEqualTo("slot-user");
    var result = resultOf(response);
    assertThat(result.status()).isEqualTo("SUCCEEDED");
    JsonNode resultJson = MAPPER.readTree(result.result());
    assertThat(resultJson.get("snapshotRef").asString()).isEqualTo("test-snap-ref");

    assertThat(resultJson.has("sizeBytes")).isFalse();
  }

  @Test
  void snapshotReportsSizeBytesFromLocalStore() throws Exception {
    snapshotStore.save("sized-ref", new byte[] {1, 2, 3, 4});
    driver.snapshotRefToReturn = "sized-ref";

    JsonRpcResponse response = dispatch("slot.snapshot", "op-3b", "slot-3b", shellPayload());

    JsonNode resultJson = MAPPER.readTree(resultOf(response).result());
    assertThat(resultJson.get("sizeBytes").asLong()).isEqualTo(4L);
  }

  @Test
  void deprovisionMapsToDriver() {
    JsonRpcResponse response = dispatch("slot.deprovision", "op-4", "slot-4", shellPayload());

    assertThat(driver.deprovisionCalls).hasSize(1);
    assertThat(driver.deprovisionPoolCalls).isEmpty();
    assertThat(driver.deprovisionCalls.get(0).resourceName()).isEqualTo("kg-final");
    assertThat(driver.deprovisionCalls.get(0).slotUsername()).isEqualTo("slot-user");
    assertThat(resultOf(response).status()).isEqualTo("SUCCEEDED");
    assertThat(resultOf(response).result()).isNull();
  }

  @Test
  void provisionMapsToDriverWithSlotCredentials() {
    JsonRpcResponse response =
        dispatch(
            "slot.provision",
            "op-5",
            "slot-5",
            """
            {"category":"testcat","seed":{"category":"testcat"},
             "resourceName":"kg-final","slotUsername":"slot-user","slotPassword":"slot-pass",
             "connection":{"category":"testcat"}}\
            """);

    assertThat(driver.provisionCalls).hasSize(1);
    SeedRequest req = driver.provisionCalls.get(0).request();
    assertThat(req.resourceName()).isEqualTo("kg-final");
    assertThat(req.slotCredentials().username()).isEqualTo("slot-user");
    assertThat(req.slotCredentials().password()).isEqualTo("slot-pass");
    assertThat(req.connection())
        .as("connection 取 payload 携带的 slot 行值（R2-4——实例重注册改地址后两拓扑不分叉）")
        .isInstanceOf(TestConnection.class);
    assertThat(driver.provisionCalls.get(0).payload()).isInstanceOf(TestSeedPayload.class);
    assertThat(resultOf(response).status()).isEqualTo("SUCCEEDED");
  }

  @Test
  void provisionWithEmptyContentIsNoop() {
    JsonRpcResponse response =
        dispatch(
            "slot.provision",
            "op-5b",
            "slot-5b",
            """
            {"category":"testcat",
             "resourceName":"kg-final","slotUsername":"slot-user","slotPassword":"slot-pass"}\
            """);

    assertThat(driver.provisionCalls).isEmpty();
    assertThat(resultOf(response).status()).isEqualTo("SUCCEEDED");
  }

  @Test
  void provisionWithTokenCredentialsMapsToDriver() {
    JsonRpcResponse response =
        dispatch(
            "slot.provision",
            "op-5c",
            "slot-5c",
            """
            {"category":"testcat","seed":{"category":"testcat"},
             "resourceName":"kg-final","slotUsername":"slot-user","slotToken":"tok-123",
             "connection":{"category":"testcat"}}\
            """);

    assertThat(driver.provisionCalls).hasSize(1);
    assertThat(driver.provisionCalls.get(0).request().slotCredentials().token())
        .isEqualTo("tok-123");
    assertThat(resultOf(response).status()).isEqualTo("SUCCEEDED");
  }

  @Test
  void restoreRoutesByStepFieldToKernelOverloads() {
    JsonRpcResponse shellStep =
        dispatch(
            "slot.restore",
            "op-6",
            "slot-6",
            """
            {"category":"testcat","spec":{"category":"testcat"},
             "resourceName":"kg-final","snapshotRef":"ref-1","step":"shell"}\
            """);
    JsonRpcResponse seedStep =
        dispatch(
            "slot.restore",
            "op-6b",
            "slot-6",
            """
            {"category":"testcat","spec":{"category":"testcat"},
             "resourceName":"kg-final","slotUsername":"slot-user","slotPassword":"slot-pass",
             "connection":{"category":"testcat"},"snapshotRef":"ref-1","step":"seed"}\
            """);

    assertThat(driver.restoreCalls).hasSize(1);
    assertThat(driver.restoreCalls.get(0).resourceName()).isEqualTo("kg-final");
    assertThat(driver.restoreSeedCalls).hasSize(1);
    assertThat(driver.restoreSeedCalls.get(0).snapshotRef()).isEqualTo("ref-1");
    assertThat(driver.restoreSeedCalls.get(0).request().slotCredentials().username())
        .isEqualTo("slot-user");
    assertThat(driver.restoreSeedCalls.get(0).request().connection())
        .as("restore seed 步 connection 同取 payload 携带的 slot 行值（R2-4）")
        .isInstanceOf(TestConnection.class);
    assertThat(resultOf(shellStep).status()).isEqualTo("SUCCEEDED");
    assertThat(resultOf(seedStep).status()).isEqualTo("SUCCEEDED");
  }

  @Test
  void restoreWithUnknownStepReportsFailed() {
    JsonRpcResponse response =
        dispatch(
            "slot.restore",
            "op-6c",
            "slot-6",
            """
            {"category":"testcat","resourceName":"kg-final",
             "snapshotRef":"ref-1","step":"sideways"}\
            """);

    assertThat(driver.restoreCalls).isEmpty();
    assertThat(driver.restoreSeedCalls).isEmpty();
    var result = resultOf(response);
    assertThat(result.status()).isEqualTo("FAILED");
    JsonNode error = MAPPER.readTree(result.result());
    assertThat(error.get("httpStatus").asInt()).isEqualTo(400);
    assertThat(error.get("message").asString()).contains("step");
  }

  @Test
  void provisionAndRestoreWithoutSlotCredentialsPassNullThrough() {
    JsonRpcResponse restoreSeed =
        dispatch(
            "slot.restore",
            "op-9",
            "slot-9",
            """
            {"category":"testcat","spec":{"category":"testcat"},
             "resourceName":"kg-final","connection":{"category":"testcat"},"snapshotRef":"ref-1",
             "step":"seed"}\
            """);
    JsonRpcResponse provision =
        dispatch(
            "slot.provision",
            "op-9b",
            "slot-9b",
            """
            {"category":"testcat","seed":{"category":"testcat"},
             "resourceName":"kg-final","connection":{"category":"testcat"}}\
            """);

    assertThat(driver.restoreSeedCalls).hasSize(1);
    assertThat(driver.restoreSeedCalls.get(0).request().slotCredentials()).isNull();
    assertThat(driver.provisionCalls).hasSize(1);
    assertThat(driver.provisionCalls.get(0).request().slotCredentials()).isNull();
    for (JsonRpcResponse response : List.of(restoreSeed, provision)) {
      var result = resultOf(response);
      assertThat(result.status()).isEqualTo("SUCCEEDED");
    }

    assertThat(executor.reconcileReport("op-9").state())
        .isEqualTo(AgentOperationExecutor.ReconcileState.COMPLETED);
    assertThat(executor.reconcileReport("op-9").outcome().status()).isEqualTo("SUCCEEDED");
  }

  @Test
  void probeHealthAssemblesSlotAndReportsResult() {
    JsonRpcResponse response =
        dispatch(
            "slot.probe_health",
            "op-ph",
            "slot-ph",
            """
            {"category":"testcat","resourceName":"kg-final","slotUsername":"slot-user",
             "slotPassword":"slot-pass","status":"PROVISIONED"}\
            """);

    assertThat(driver.probeHealthCalls).hasSize(1);
    Slot probed = driver.probeHealthCalls.get(0);
    assertThat(probed.slotId()).isEqualTo("slot-ph");
    assertThat(probed.category()).isEqualTo("testcat");
    assertThat(probed.resourceName()).isEqualTo("kg-final");
    assertThat(probed.status()).isEqualTo(SlotStatus.PROVISIONED);

    assertThat(probed.credentials()).isEqualTo(new SlotCredentials("slot-user", "slot-pass", null));

    assertThat(probed.instance().name()).isEqualTo("inst-1");
    assertThat(probed.instance().endpoint()).isEqualTo("inst-1:5432");
    JsonNode resultJson = MAPPER.readTree(resultOf(response).result());
    assertThat(resultJson.get("slotId").asString()).isEqualTo("slot-ph");
    assertThat(resultJson.get("status").asString()).isEqualTo("PROVISIONED");
    assertThat(resultJson.get("healthDetail").asString()).isEqualTo("green");
  }

  @Test
  void probeLogsMapsPagingParams() {
    JsonRpcResponse response =
        dispatch(
            "slot.probe_logs",
            "op-pl",
            "slot-pl",
            """
            {"category":"testcat","spec":{"category":"testcat"},"resourceName":"kg-final",
             "page":2,"size":50,"query":"error"}\
            """);

    assertThat(driver.probeLogsCalls).hasSize(1);
    assertThat(driver.probeLogsCalls.get(0).page()).isEqualTo(2);
    assertThat(driver.probeLogsCalls.get(0).size()).isEqualTo(50);
    assertThat(driver.probeLogsCalls.get(0).query()).isEqualTo("error");
    assertThat(driver.probeLogsCalls.get(0).request().resourceName()).isEqualTo("kg-final");
    JsonNode resultJson = MAPPER.readTree(resultOf(response).result());
    assertThat(resultJson.get("page").asInt()).isEqualTo(2);
    assertThat(resultJson.get("total").asLong()).isEqualTo(0L);
  }

  @Test
  void probeLogsWithoutPagingReportsFailed() {
    JsonRpcResponse response =
        dispatch(
            "slot.probe_logs",
            "op-pl2",
            "slot-pl2",
            "{\"category\":\"testcat\",\"resourceName\":\"kg-final\"}");

    assertThat(driver.probeLogsCalls).isEmpty();
    JsonNode error = MAPPER.readTree(resultOf(response).result());
    assertThat(resultOf(response).status()).isEqualTo("FAILED");
    assertThat(error.get("message").asString()).contains("page");
  }

  @Test
  void oversizedResultBecomesCompact502FailureAndRemainsAcknowledgeable() {
    driver.logsProbeResultToReturn =
        new ProbeResult.LogsProbe(
            "slot-pl-large", 1, 50, 1L, List.of(Map.of("line", "x".repeat(9 * 1024 * 1024))));

    JsonRpcResponse response =
        dispatch(
            "slot.probe_logs",
            "op-pl-large",
            "slot-pl-large",
            "{\"category\":\"testcat\",\"resourceName\":\"kg-final\",\"page\":1,\"size\":50}");

    JsonNode error = responseErrorOf(response);
    assertThat(error.get("httpStatus").asInt()).isEqualTo(502);
    assertThat(error.get("messageKey").asString()).isEqualTo("kailash.agent.response_too_large");
    assertThat(error.get("args").get(1).asLong()).isEqualTo(8_388_608L);

    assertThat(error.get("args").get(2).asString()).isEqualTo("PROBE_LOGS");
    assertThat(driver.deprovisionCalls).isEmpty();
    assertThat(executor.reconcileReport("op-pl-large").state())
        .isEqualTo(AgentOperationExecutor.ReconcileState.COMPLETED);
    assertThat(executor.reconcileReport("op-pl-large").outcome().status()).isEqualTo("FAILED");
    executor.handleAck("op-pl-large");
    assertThat(executor.reconcileReport("op-pl-large").state())
        .isEqualTo(AgentOperationExecutor.ReconcileState.NOT_RECEIVED);
  }

  @Test
  void resultAtBareLimitButOverNotifyEnvelopeIsCompacted() {
    long limit = JsonRpcMessageLimits.DEFAULT_MAX_MESSAGE_BYTES;
    String operationId = "op-envelope-boundary";
    ProbeResult.LogsProbe baseline =
        new ProbeResult.LogsProbe("slot-boundary", 1, 50, 1L, List.of(Map.of("line", "")));
    AgentMessages.OpReport baselineReport =
        new AgentMessages.OpReport(
            operationId, "completed", "SUCCEEDED", MAPPER.writeValueAsString(baseline));
    long baselineBytes = JsonRpcMessageLimits.utf8Length(MAPPER.writeValueAsString(baselineReport));
    int extra = (int) (limit - baselineBytes);
    assertThat(extra).isPositive();

    driver.logsProbeResultToReturn =
        new ProbeResult.LogsProbe(
            "slot-boundary", 1, 50, 1L, List.of(Map.of("line", "x".repeat(extra))));
    AgentMessages.OpReport boundaryReport =
        new AgentMessages.OpReport(
            operationId,
            "completed",
            "SUCCEEDED",
            MAPPER.writeValueAsString(driver.logsProbeResultToReturn));
    long bareBytes = JsonRpcMessageLimits.utf8Length(MAPPER.writeValueAsString(boundaryReport));
    long notifyBytes =
        JsonRpcMessageLimits.utf8Length(
            MAPPER.writeValueAsString(
                JsonRpcRequest.notify("agent.results", List.of(boundaryReport))));
    assertThat(bareBytes).isLessThanOrEqualTo(limit);
    assertThat(notifyBytes).isGreaterThan(limit);

    JsonRpcResponse response =
        dispatch(
            "slot.probe_logs",
            operationId,
            "slot-boundary",
            "{\"category\":\"testcat\",\"resourceName\":\"kg-final\",\"page\":1,\"size\":50}");

    JsonNode error = responseErrorOf(response);
    assertThat(error.get("httpStatus").asInt()).isEqualTo(502);
    assertThat(error.get("messageKey").asString()).isEqualTo("kailash.agent.response_too_large");
  }

  @Test
  void earlyExitIsEscapeAware_quoteHeavyResultStillCompacted() {

    driver.logsProbeResultToReturn =
        new ProbeResult.LogsProbe(
            "slot-pl-quotes", 1, 50, 1L, List.of(Map.of("line", "\"\"\"".repeat(830_000))));

    JsonRpcResponse response =
        dispatch(
            "slot.probe_logs",
            "op-pl-quotes",
            "slot-pl-quotes",
            "{\"category\":\"testcat\",\"resourceName\":\"kg-final\",\"page\":1,\"size\":50}");

    JsonNode error = responseErrorOf(response);
    assertThat(error.get("httpStatus").asInt()).isEqualTo(502);
    assertThat(error.get("messageKey").asString()).isEqualTo("kailash.agent.response_too_large");
    assertThat(error.get("args").get(1).asLong()).isEqualTo(8_388_608L);
  }

  @Test
  void oversizedLoneHighSurrogateBecomesCompact502WithoutRetainingOriginalResult() {
    String loneHighSurrogate = "\uD83D".repeat(3 * 1024 * 1024);
    driver.logsProbeResultToReturn =
        new ProbeResult.LogsProbe(
            "slot-pl-lone-surrogate", 1, 50, 1L, List.of(Map.of("line", loneHighSurrogate)));

    JsonRpcResponse response =
        dispatch(
            "slot.probe_logs",
            "op-pl-lone-surrogate",
            "slot-pl-lone-surrogate",
            "{\"category\":\"testcat\",\"resourceName\":\"kg-final\",\"page\":1,\"size\":50}");

    JsonNode error = responseErrorOf(response);
    assertThat(error.get("httpStatus").asInt()).isEqualTo(502);
    assertThat(error.get("messageKey").asString()).isEqualTo("kailash.agent.response_too_large");
    assertThat(AgentOperationExecutor.escapedUtf8Length(loneHighSurrogate))
        .isEqualTo(18L * 1024 * 1024);
    assertThat(error.get("args").get(0).asLong()).isGreaterThan(8_388_608L);
    assertThat(error.get("args").get(1).asLong()).isEqualTo(8_388_608L);
    var reconciliation = executor.reconcileReport("op-pl-lone-surrogate");
    assertThat(reconciliation.state()).isEqualTo(AgentOperationExecutor.ReconcileState.COMPLETED);
    assertThat(reconciliation.outcome().status()).isEqualTo("FAILED");
    assertThat(reconciliation.outcome().result())
        .isEqualTo(resultOf(response).result())
        .doesNotContain("ud83d");
  }

  @Test
  void escapedUtf8LengthCoversAsciiEscapesUnicodeAndSurrogates() {
    assertThat(AgentOperationExecutor.escapedUtf8Length("a\u0001é\u0800中😀\"\\\n"))
        .isEqualTo(1 + 6 + 2 + 3 + 3 + 4 + 2 + 2 + 2);
    assertThat(AgentOperationExecutor.escapedUtf8Length("\uD83D")).isEqualTo(6);
    assertThat(AgentOperationExecutor.escapedUtf8Length("\uDE00")).isEqualTo(6);
    assertThat(AgentOperationExecutor.escapedUtf8Length("\uD83D\uDE00")).isEqualTo(4);
    assertThat(AgentOperationExecutor.escapedUtf8Length("\uD83D\uD83D\uDE00")).isEqualTo(10);
    assertThat(AgentOperationExecutor.escapedUtf8Length("")).isZero();
  }

  @Test
  void approximateOverestimateStillUsesExactEncodingBeforeRejecting() {
    executor =
        new AgentOperationExecutor(
            catalog(),
            new DefaultAgentKernel(stripes, new AgentDriverRegistry(List.of(driver))),
            new AgentSpecModules(List.of(new TestSpecModule())),
            snapshotStore,
            MAPPER,
            stripes,
            512);
    dispatcher = new JsonRpcDispatcher();
    executor.registerSlotHandlers(dispatcher);
    driver.logsProbeResultToReturn =
        new ProbeResult.LogsProbe(
            "slot-small-limit", 1, 50, 1L, List.of(Map.of("line", "x".repeat(100))));

    JsonRpcResponse response =
        dispatch(
            "slot.probe_logs",
            "op-small-limit",
            "slot-small-limit",
            "{\"category\":\"testcat\",\"resourceName\":\"kg-final\",\"page\":1,\"size\":50}");

    assertThat(response.error()).isNull();
    assertThat(resultOf(response).result()).contains("slot-small-limit");
    assertThat(executor.reconcileReport("op-small-limit").outcome().status())
        .isEqualTo("SUCCEEDED");
  }

  @Test
  void probeStatsAssemblesSlotAndReportsResult() {
    JsonRpcResponse response =
        dispatch(
            "slot.probe_stats",
            "op-ps",
            "slot-ps",
            """
            {"category":"testcat","resourceName":"kg-final","status":"ALLOCATED"}\
            """);

    assertThat(driver.probeStatsCalls).hasSize(1);
    assertThat(driver.probeStatsCalls.get(0).resourceName()).isEqualTo("kg-final");
    JsonNode resultJson = MAPPER.readTree(resultOf(response).result());
    assertThat(resultJson.get("slotId").asString()).isEqualTo("slot-ps");
    assertThat(resultJson.get("docCount").asLong()).isEqualTo(7L);
  }

  @Test
  void probeHealthRestoresConnectionFromPayload() {
    JsonRpcResponse response =
        dispatch(
            "slot.probe_health",
            "op-ph-conn",
            "slot-ph-conn",
            """
            {
              "category": "testcat",
              "resourceName": "kg-final",
              "status": "ALLOCATED",
              "connection": {"category": "testcat", "scheme": "redis", "host": "proxy", "port": 6379}
            }
            """);

    assertThat(resultOf(response).status()).isEqualTo("SUCCEEDED");
    assertThat(driver.probeHealthCalls).hasSize(1);
    assertThat(driver.probeHealthCalls.get(0).connection()).isInstanceOf(TestConnection.class);
    assertThat(driver.probeHealthCalls.get(0).connection().host()).isEqualTo("proxy");
  }

  @Test
  void probeHealthPassesNullConnectionToDriverWhenPayloadOmitsIt() {
    JsonRpcResponse response =
        dispatch(
            "slot.probe_health",
            "op-ph-no-conn",
            "slot-ph-no-conn",
            """
            {"category": "testcat", "resourceName": "kg-final", "status": "ALLOCATED"}
            """);

    assertThat(resultOf(response).status()).isEqualTo("SUCCEEDED");
    assertThat(driver.probeHealthCalls).hasSize(1);
    assertThat(driver.probeHealthCalls.get(0).connection()).isNull();
  }

  @Test
  void probeHealthRejectsInvalidConnectionType() {
    JsonRpcResponse response =
        dispatch(
            "slot.probe_health",
            "op-ph-bad-conn",
            "slot-ph-bad-conn",
            """
            {
              "category": "testcat",
              "resourceName": "kg-final",
              "status": "ALLOCATED",
              "connection": {"category": "unknown"}
            }
            """);

    var result = resultOf(response);
    assertThat(result.status()).isEqualTo("FAILED");
    JsonNode error = MAPPER.readTree(result.result());
    assertThat(error.get("messageKey").asString()).contains("InvalidTypeIdException");
    assertThat(error.get("message").asString()).contains("unknown");
    assertThat(driver.probeHealthCalls).isEmpty();
  }

  @Test
  void probeBypassesSlotLockWhileLockHeld() throws Exception {
    CountDownLatch holdStarted = new CountDownLatch(1);
    CountDownLatch holdRelease = new CountDownLatch(1);

    Thread holder =
        new Thread(
            () ->
                stripes.execute(
                    "slot-ph-bypass",
                    () -> {
                      holdStarted.countDown();
                      awaitLatch(holdRelease);
                      return null;
                    }),
            "probe-bypass-holder");
    holder.setDaemon(true);
    holder.start();
    assertThat(holdStarted.await(5, TimeUnit.SECONDS)).isTrue();

    CompletableFuture<JsonRpcResponse> probe =
        dispatcher.dispatchAsync(probeHealthRequest("op-ph-bypass", "slot-ph-bypass", 40L));

    assertThat(probe.isDone()).as("锁被持有期间 probe 必须同步完成（不取锁）——未完成即回归为取锁排队").isTrue();
    assertThat(driver.probeHealthCalls).hasSize(1);
    assertThat(resultOf(probe.get(5, TimeUnit.SECONDS)).status()).isEqualTo("SUCCEEDED");
    holdRelease.countDown();
    holder.join(5_000);
  }

  private static void awaitLatch(CountDownLatch latch) {
    awaitLatch(latch, 10);
  }

  private static void awaitLatch(CountDownLatch latch, long seconds) {
    try {
      assertThat(latch.await(seconds, TimeUnit.SECONDS)).isTrue();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("interrupted while awaiting latch", e);
    }
  }

  @Test
  void probeJoinsReceivedBookkeepingButNotBusyCount() throws Exception {
    CountDownLatch probeRelease = new CountDownLatch(1);
    driver.probeHealthBlocker = probeRelease;
    CompletableFuture<JsonRpcResponse> probe =
        CompletableFuture.supplyAsync(
            () -> dispatcher.dispatch(probeHealthRequest("op-ph-busy", "slot-ph-busy", 41L)));
    assertThat(driver.probeHealthStarted.await(5, TimeUnit.SECONDS)).isTrue();

    assertThat(executor.busy()).as("probe 不占条——在飞条计数不因 probe 置真").isFalse();
    assertThat(executor.reconcileReport("op-ph-busy").state())
        .as("probe 执行中进 received 簿记——对账回答 inflight（引擎行保持未决）")
        .isEqualTo(AgentOperationExecutor.ReconcileState.INFLIGHT);

    probeRelease.countDown();
    assertThat(resultOf(probe.get(5, TimeUnit.SECONDS)).status()).isEqualTo("SUCCEEDED");

    assertThat(executor.reconcileReport("op-ph-busy").state())
        .isEqualTo(AgentOperationExecutor.ReconcileState.COMPLETED);
    executor.handleAck("op-ph-busy");
    assertThat(executor.reconcileReport("op-ph-busy").state())
        .isEqualTo(AgentOperationExecutor.ReconcileState.NOT_RECEIVED);
  }

  @Test
  void inflightAskedProbeCompletionReportsViaResultsSink() throws Exception {
    executor.registerReconcileHandler(dispatcher);
    List<AgentMessages.OpReport> sent = new ArrayList<>();
    executor.resultsSink(sent::addAll);

    CountDownLatch probeRelease = new CountDownLatch(1);
    driver.probeHealthBlocker = probeRelease;
    CompletableFuture<JsonRpcResponse> probe =
        CompletableFuture.supplyAsync(
            () -> dispatcher.dispatch(probeHealthRequest("op-probe-r", "slot-probe-r", 43L)));
    assertThat(driver.probeHealthStarted.await(5, TimeUnit.SECONDS)).isTrue();

    dispatcher.dispatch(JsonRpcRequest.call("agent.reconcileOps", List.of("op-probe-r"), 16L));

    probeRelease.countDown();
    assertThat(resultOf(probe.get(5, TimeUnit.SECONDS)).status()).isEqualTo("SUCCEEDED");

    long deadline = System.currentTimeMillis() + 5_000;
    while (sent.isEmpty() && System.currentTimeMillis() < deadline) {
      Thread.sleep(10);
    }
    assertThat(sent).as("被问过 inflight 的 probe 完成时恰好发出一条补报").hasSize(1);
    AgentMessages.OpReport report = sent.get(0);
    assertThat(report.operationId()).isEqualTo("op-probe-r");
    assertThat(report.state()).isEqualTo("completed");
    assertThat(report.outcome()).isEqualTo("SUCCEEDED");
  }

  private static JsonRpcRequest probeHealthRequest(String operationId, String slotId, long rpcId) {
    return JsonRpcRequest.call(
        "slot.probe_health",
        Map.of(
            "operationId",
            operationId,
            "slotId",
            slotId,
            "instanceName",
            "inst-1",
            "payload",
            "{\"category\":\"testcat\",\"resourceName\":\"kg-final\",\"status\":\"PROVISIONED\"}"),
        rpcId);
  }

  @Test
  void lockWaitTimeoutReportsFailedWithoutQueueing() throws Exception {
    CountDownLatch holdStarted = new CountDownLatch(1);
    CountDownLatch holdRelease = new CountDownLatch(1);
    Thread holder =
        new Thread(
            () ->
                stripes.execute(
                    "slot-lock-to",
                    () -> {
                      holdStarted.countDown();

                      awaitLatch(holdRelease, 30);
                      return null;
                    }),
            "lock-timeout-holder");
    holder.setDaemon(true);
    holder.start();
    assertThat(holdStarted.await(5, TimeUnit.SECONDS)).isTrue();

    CompletableFuture<Object> blocked =
        dispatchAsync(
            "acquire",
            JsonRpcRequest.call(
                "slot.acquire",
                Map.of(
                    "operationId",
                    "op-lock-to",
                    "slotId",
                    "slot-lock-to",
                    "instanceName",
                    "inst-1",
                    "payload",
                    acquirePayload()),
                50L));
    Object response = blocked.get(AgentStripeExecutor.LOCK_WAIT_SECONDS + 15, TimeUnit.SECONDS);
    holdRelease.countDown();
    holder.join(5_000);

    assertThat(response).isInstanceOf(JsonRpcResponse.class);
    var result = resultOf((JsonRpcResponse) response);
    assertThat(result.status()).isEqualTo("FAILED");
    JsonNode error = MAPPER.readTree(result.result());
    assertThat(error.get("httpStatus").asInt()).isEqualTo(400);
    assertThat(error.get("messageKey").asString()).isEqualTo("kailash.invalid_argument");
    assertThat(error.get("message").asString()).contains("slot busy on agent");

    assertThat(driver.acquireCalls).isEmpty();

    assertThat(executor.reconcileReport("op-lock-to").state())
        .isEqualTo(AgentOperationExecutor.ReconcileState.NOT_RECEIVED);
  }

  @Test
  void driverFailureReportsFailed() {
    driver.acquireFailure = new BusinessException(SlotErrorCode.SLOT_TTL_EXPIRED, "pg boom");

    JsonRpcResponse response = dispatch("slot.acquire", "op-7", "slot-7", acquirePayload());

    var result = resultOf(response);
    assertThat(result.status()).isEqualTo("FAILED");
    RemoteErrors.ErrorPayload expected = RemoteErrors.fromException(driver.acquireFailure);
    JsonNode error = MAPPER.readTree(result.result());
    assertThat(error.get("httpStatus").asInt()).isEqualTo(expected.httpStatus());
    assertThat(error.get("httpStatus").asInt()).isEqualTo(410);
    assertThat(error.get("messageKey").asString()).isEqualTo(expected.messageKey());
    assertThat(error.get("message").asString()).isEqualTo(expected.message());
    assertThat(driver.provisionCalls).isEmpty();
    assertThat(driver.deprovisionCalls).isEmpty();
  }

  @Test
  void unknownCategoryReportsFailed() {
    assertThatCode(
            () ->
                dispatch(
                    "slot.acquire",
                    "op-8",
                    "slot-8",
                    """
                    {"category":"nosuchcat","spec":{"category":"nosuchcat"},"resourceName":"kg-x"}\
                    """))
        .doesNotThrowAnyException();

    JsonRpcResponse response = lastResponse;
    var result = resultOf(response);
    assertThat(result.status()).isEqualTo("FAILED");
    JsonNode error = MAPPER.readTree(result.result());
    assertThat(error.get("httpStatus").asInt()).isEqualTo(400);
    assertThat(error.get("message").asString()).contains("nosuchcat");
  }

  @Test
  void malformedParamsReportFailedWithoutTouchingDriver() {
    JsonRpcResponse response =
        dispatchRaw("slot.acquire", Map.of("slotId", "slot-x", "instanceName", "inst-1"));

    assertThat(driver.acquireCalls).isEmpty();
    var result = resultOf(response);
    assertThat(result.status()).isEqualTo("FAILED");
    JsonNode error = MAPPER.readTree(result.result());
    assertThat(error.get("httpStatus").asInt()).isEqualTo(400);
    assertThat(error.get("message").asString()).contains("operationId");
  }

  @Test
  void ackClearsUnconfirmedTable() {
    dispatch("slot.deprovision", "op-ack-1", "slot-a", shellPayload());
    assertThat(executor.reconcileReport("op-ack-1").state())
        .isEqualTo(AgentOperationExecutor.ReconcileState.COMPLETED);

    executor.handleAck("op-ack-1");

    assertThat(executor.reconcileReport("op-ack-1").state())
        .isEqualTo(AgentOperationExecutor.ReconcileState.NOT_RECEIVED);

    assertThatCode(() -> executor.handleAck("op-ack-1")).doesNotThrowAnyException();
    assertThatCode(() -> executor.handleAck("op-unknown")).doesNotThrowAnyException();
  }

  @Test
  void reconcileReportReflectsInFlightAndUnknownOps() throws Exception {

    assertThat(executor.reconcileReport("op-never").state())
        .isEqualTo(AgentOperationExecutor.ReconcileState.NOT_RECEIVED);

    CountDownLatch release = new CountDownLatch(1);
    driver.acquireBlocker = release;
    CompletableFuture<Object> future =
        dispatchAsync(
            "ACQUIRE",
            JsonRpcRequest.call(
                "slot.acquire",
                Map.of(
                    "operationId", "op-inflight",
                    "slotId", "slot-i",
                    "instanceName", "inst-1",
                    "payload", acquirePayload()),
                99L));
    awaitState("op-inflight", AgentOperationExecutor.ReconcileState.INFLIGHT);
    assertThat(executor.busy()).as("在飞期间 busy（快照对账互斥门）").isTrue();

    release.countDown();
    future.get(5, TimeUnit.SECONDS);
    awaitState("op-inflight", AgentOperationExecutor.ReconcileState.COMPLETED);
    long deadline = System.currentTimeMillis() + 5_000;
    while (executor.busy() && System.currentTimeMillis() < deadline) {
      Thread.sleep(10);
    }
    assertThat(executor.busy()).as("完成后不忙").isFalse();
  }

  @ParameterizedTest(name = "stripe={0}")
  @ValueSource(booleans = {true, false})
  void completionBookkeepingHasNoEmptyWindow(boolean stripe) throws Exception {
    String operationId = stripe ? "op-acquire-complete-window" : "op-probe-complete-window";
    String slotId = stripe ? "slot-acquire-window" : "slot-probe-window";
    CountDownLatch putEntered = new CountDownLatch(1);
    CountDownLatch releasePut = new CountDownLatch(1);
    Field unconfirmedField = AgentOperationExecutor.class.getDeclaredField("unconfirmed");
    unconfirmedField.setAccessible(true);
    Map<?, ?> originalUnconfirmed = (Map<?, ?>) unconfirmedField.get(executor);
    Field receivedField = AgentOperationExecutor.class.getDeclaredField("received");
    receivedField.setAccessible(true);
    Set<?> received = (Set<?>) receivedField.get(executor);
    ConcurrentHashMap<String, Object> blockingUnconfirmed =
        new ConcurrentHashMap<>() {
          @Override
          public Object put(String key, Object value) {
            putEntered.countDown();
            awaitLatch(releasePut);
            return super.put(key, value);
          }
        };

    unconfirmedField.set(executor, blockingUnconfirmed);
    CompletableFuture<Object> operation =
        stripe
            ? dispatchAsync(
                "ACQUIRE",
                JsonRpcRequest.call(
                    "slot.acquire",
                    Map.of(
                        "operationId",
                        operationId,
                        "slotId",
                        slotId,
                        "instanceName",
                        "inst-1",
                        "payload",
                        acquirePayload()),
                    100L))
            : CompletableFuture.supplyAsync(
                () ->
                    executor.dispatchDirectly(
                        "PROBE_HEALTH", probeHealthRequest(operationId, slotId, 101L)),
                testThreads);
    try {
      assertThat(putEntered.await(5, TimeUnit.SECONDS)).as("完成路径必须进入未确认表 put").isTrue();
      assertThat(executor.reconcileReport(operationId).state())
          .as("put 阻塞期间对账绝不能误报 notReceived")
          .isEqualTo(AgentOperationExecutor.ReconcileState.INFLIGHT);
      assertThat(received.contains(operationId)).as("put 阻塞时 received 必须仍保留该 op").isTrue();
      assertThat(operation).as("put 仍被阻塞，完成路径不能提前返回").isNotDone();

      releasePut.countDown();
      operation.get(5, TimeUnit.SECONDS);
      assertThat(received.contains(operationId)).isFalse();
      assertThat(executor.reconcileReport(operationId).state())
          .isEqualTo(AgentOperationExecutor.ReconcileState.COMPLETED);
      assertThat(executor.reconcileReport(operationId).outcome().status()).isEqualTo("SUCCEEDED");
    } finally {
      releasePut.countDown();
      unconfirmedField.set(executor, originalUnconfirmed);
    }
  }

  @Test
  void reconcileReportDoesNotCombineEmptyReadsAcrossCompletion() throws Exception {
    String operationId = "op-reconcile-read-race";
    CountDownLatch releaseOperation = new CountDownLatch(1);
    driver.acquireBlocker = releaseOperation;
    CompletableFuture<Object> operation =
        dispatchAsync(
            "ACQUIRE",
            JsonRpcRequest.call(
                "slot.acquire",
                Map.of(
                    "operationId",
                    operationId,
                    "slotId",
                    "slot-reconcile-read-race",
                    "instanceName",
                    "inst-1",
                    "payload",
                    acquirePayload()),
                102L));
    awaitState(operationId, AgentOperationExecutor.ReconcileState.INFLIGHT);

    CountDownLatch firstReadEntered = new CountDownLatch(1);
    CountDownLatch releaseFirstRead = new CountDownLatch(1);
    AtomicBoolean firstRead = new AtomicBoolean(true);
    Runnable pauseAfterFirstRead =
        () -> {
          if (firstRead.compareAndSet(true, false)) {
            firstReadEntered.countDown();
            awaitLatch(releaseFirstRead);
          }
        };
    Field unconfirmedField = AgentOperationExecutor.class.getDeclaredField("unconfirmed");
    unconfirmedField.setAccessible(true);
    Object originalUnconfirmed = unconfirmedField.get(executor);
    Field receivedField = AgentOperationExecutor.class.getDeclaredField("received");
    receivedField.setAccessible(true);
    Set<String> originalReceived = (Set<String>) receivedField.get(executor);
    ConcurrentHashMap<String, Object> pausingUnconfirmed =
        new ConcurrentHashMap<>() {
          @Override
          public Object get(Object key) {
            Object value = super.get(key);
            pauseAfterFirstRead.run();
            return value;
          }
        };
    Set<String> pausingReceived =
        new AbstractSet<>() {
          @Override
          public boolean contains(Object value) {
            boolean result = originalReceived.contains(value);
            pauseAfterFirstRead.run();
            return result;
          }

          @Override
          public boolean add(String value) {
            return originalReceived.add(value);
          }

          @Override
          public boolean remove(Object value) {
            return originalReceived.remove(value);
          }

          @Override
          public Iterator<String> iterator() {
            return originalReceived.iterator();
          }

          @Override
          public int size() {
            return originalReceived.size();
          }
        };
    unconfirmedField.set(executor, pausingUnconfirmed);
    receivedField.set(executor, pausingReceived);
    CompletableFuture<AgentOperationExecutor.ReconcileReport> reconciliation =
        CompletableFuture.supplyAsync(() -> executor.reconcileReport(operationId), testThreads);
    try {
      assertThat(firstReadEntered.await(5, TimeUnit.SECONDS)).as("读侧必须停在第一次查询之后").isTrue();
      releaseOperation.countDown();
      operation.get(5, TimeUnit.SECONDS);

      releaseFirstRead.countDown();
      assertThat(reconciliation.get(5, TimeUnit.SECONDS).state())
          .as("第一次读看到 inflight 后，完成插入不能把该次对账翻成 notReceived")
          .isEqualTo(AgentOperationExecutor.ReconcileState.INFLIGHT);
    } finally {
      releaseOperation.countDown();
      releaseFirstRead.countDown();
      unconfirmedField.set(executor, originalUnconfirmed);
      receivedField.set(executor, originalReceived);
    }
  }

  @Test
  void completedResultsSurviveUntilEngineAcknowledge() {
    dispatch("slot.deprovision", "op-survive-1", "slot-sv", shellPayload());
    dispatch("slot.acquire", "op-survive-2", "slot-sv2", acquirePayload());
    assertThat(executor.drainCompletedReports()).hasSize(2);

    assertThat(executor.reconcileReport("op-survive-1").state())
        .isEqualTo(AgentOperationExecutor.ReconcileState.COMPLETED);
    assertThat(executor.reconcileReport("op-survive-2").state())
        .isEqualTo(AgentOperationExecutor.ReconcileState.COMPLETED);
    assertThat(executor.drainCompletedReports()).hasSize(2);

    executor.handleAck("op-survive-1");
    executor.handleAck("op-survive-2");
    assertThat(executor.reconcileReport("op-survive-1").state())
        .isEqualTo(AgentOperationExecutor.ReconcileState.NOT_RECEIVED);
    assertThat(executor.drainCompletedReports()).isEmpty();
  }

  @Test
  void reconcileOpsHandlerAnswersThreeStatesWithWireContract() {
    executor.registerReconcileHandler(dispatcher);

    dispatch("slot.deprovision", "op-done", "slot-1", shellPayload());

    driver.acquireFailure = new BusinessException(SlotErrorCode.SLOT_TTL_EXPIRED, "pg boom");
    dispatch("slot.acquire", "op-fail", "slot-2", acquirePayload());

    JsonRpcResponse response =
        dispatcher.dispatch(
            JsonRpcRequest.call(
                "agent.reconcileOps", List.of("op-done", "op-fail", "op-never"), 5L));

    assertThat(response.error()).isNull();
    JsonNode reports = MAPPER.valueToTree(response.result());
    assertThat(reports.isArray()).isTrue();
    assertThat(reports.size()).isEqualTo(3);
    JsonNode done = reportOf(reports, "op-done");
    assertThat(done.get("state").asString()).isEqualTo("completed");
    assertThat(done.get("outcome").asString()).isEqualTo("SUCCEEDED");
    assertThat(done.hasNonNull("result"))
        .as("void op 的 completed 结果为 null（JSON null，非缺席成员）")
        .isFalse();
    JsonNode failed = reportOf(reports, "op-fail");
    assertThat(failed.get("state").asString()).isEqualTo("completed");
    assertThat(failed.get("outcome").asString()).isEqualTo("FAILED");

    RemoteErrors.ErrorPayload expected = RemoteErrors.fromException(driver.acquireFailure);
    JsonNode error = MAPPER.readTree(failed.get("result").asString()).get("error");
    assertThat(error.get("httpStatus").asInt()).isEqualTo(expected.httpStatus());
    assertThat(error.get("messageKey").asString()).isEqualTo(expected.messageKey());
    JsonNode never = reportOf(reports, "op-never");
    assertThat(never.get("state").asString()).isEqualTo("notReceived");
    assertThat(never.get("outcome").isNull()).isTrue();
  }

  @Test
  void reconcileOpsHandlerRejectsMalformedParams() {
    executor.registerReconcileHandler(dispatcher);

    JsonRpcResponse response =
        dispatcher.dispatch(
            JsonRpcRequest.call("agent.reconcileOps", Map.of("operationId", "op-x"), 6L));

    assertThat(response.error()).as("非数组 params 必须回结构化 error").isNotNull();
  }

  @Test
  void reconcileOpsHandlerRejectsBlankOperationId() {
    executor.registerReconcileHandler(dispatcher);

    JsonRpcResponse response =
        dispatcher.dispatch(JsonRpcRequest.call("agent.reconcileOps", List.of("op-ok", " "), 7L));

    assertThat(response.error()).as("空白 id 必须整批拒绝").isNotNull();
  }

  @Test
  void reconcileOpsHandlerRejectsNullParams() {
    executor.registerReconcileHandler(dispatcher);

    JsonRpcResponse response =
        dispatcher.dispatch(JsonRpcRequest.call("agent.reconcileOps", null, 11L));

    assertThat(response.error()).as("null params 必须回结构化 error").isNotNull();
  }

  @Test
  void reconcileOpsHandlerRejectsNonStringEntry() {
    executor.registerReconcileHandler(dispatcher);

    JsonRpcResponse response =
        dispatcher.dispatch(JsonRpcRequest.call("agent.reconcileOps", List.of("op-ok", 42), 12L));

    assertThat(response.error()).as("非字符串条目必须整批拒绝").isNotNull();
  }

  @Test
  void reconcileOpsHandlerAnswersInflightForInFlightOp() throws Exception {
    executor.registerReconcileHandler(dispatcher);
    CountDownLatch release = new CountDownLatch(1);
    driver.acquireBlocker = release;
    CompletableFuture<Object> future =
        dispatchAsync(
            "ACQUIRE",
            JsonRpcRequest.call(
                "slot.acquire",
                Map.of(
                    "operationId", "op-inflight-2",
                    "slotId", "slot-i2",
                    "instanceName", "inst-1",
                    "payload", acquirePayload()),
                20L));
    awaitState("op-inflight-2", AgentOperationExecutor.ReconcileState.INFLIGHT);

    JsonRpcResponse response =
        dispatcher.dispatch(
            JsonRpcRequest.call("agent.reconcileOps", List.of("op-inflight-2"), 13L));

    JsonNode reports = MAPPER.valueToTree(response.result());
    assertThat(reportOf(reports, "op-inflight-2").get("state").asString()).isEqualTo("inflight");
    release.countDown();
    future.get(5, TimeUnit.SECONDS);
    assertThat(executor.reconcileReport("op-inflight-2").state())
        .isEqualTo(AgentOperationExecutor.ReconcileState.COMPLETED);
  }

  @Test
  void inflightAskedOpCompletionReportsViaResultsSink() throws Exception {
    executor.registerReconcileHandler(dispatcher);
    List<AgentMessages.OpReport> sent = new ArrayList<>();
    executor.resultsSink(sent::addAll);

    CountDownLatch release = new CountDownLatch(1);
    driver.acquireBlocker = release;
    CompletableFuture<Object> future =
        dispatchAsync(
            "ACQUIRE",
            JsonRpcRequest.call(
                "slot.acquire",
                Map.of(
                    "operationId", "op-report-1",
                    "slotId", "slot-r1",
                    "instanceName", "inst-1",
                    "payload", acquirePayload()),
                30L));
    awaitState("op-report-1", AgentOperationExecutor.ReconcileState.INFLIGHT);

    dispatcher.dispatch(JsonRpcRequest.call("agent.reconcileOps", List.of("op-report-1"), 14L));

    release.countDown();
    future.get(5, TimeUnit.SECONDS);

    long deadline = System.currentTimeMillis() + 5_000;
    while (sent.isEmpty() && System.currentTimeMillis() < deadline) {
      Thread.sleep(10);
    }
    assertThat(sent).as("被问过 inflight 的 op 完成时恰好发出一条补报").hasSize(1);
    AgentMessages.OpReport report = sent.get(0);
    assertThat(report.operationId()).isEqualTo("op-report-1");
    assertThat(report.state()).isEqualTo("completed");
    assertThat(report.outcome()).isEqualTo("SUCCEEDED");
    JsonNode resultJson = MAPPER.readTree(report.result());
    assertThat(resultJson.get("resourceName").asString()).isEqualTo("kg-final");

    dispatch("slot.deprovision", "op-report-plain", "slot-plain", shellPayload());
    Thread.sleep(200);
    assertThat(sent).as("未被问过的 op 完成不发 agent.results").hasSize(1);
  }

  @Test
  void completionBetweenInflightReadAndRegistrationStillReportsExactlyOnce() throws Exception {
    String operationId = "op-report-registration-race";
    CountDownLatch statusRead = new CountDownLatch(1);
    CountDownLatch releaseStatusRead = new CountDownLatch(1);
    AtomicBoolean pauseReconcile = new AtomicBoolean();
    executor =
        new AgentOperationExecutor(
            catalog(),
            new DefaultAgentKernel(stripes, new AgentDriverRegistry(List.of(driver))),
            new AgentSpecModules(List.of(new TestSpecModule())),
            snapshotStore,
            MAPPER,
            stripes,
            JsonRpcMessageLimits.DEFAULT_MAX_MESSAGE_BYTES) {
          @Override
          public ReconcileReport reconcileReport(String requestedOperationId) {
            ReconcileReport report = super.reconcileReport(requestedOperationId);
            if (operationId.equals(requestedOperationId) && pauseReconcile.get()) {
              statusRead.countDown();
              awaitLatch(releaseStatusRead);
            }
            return report;
          }
        };
    dispatcher = new JsonRpcDispatcher();
    executor.registerSlotHandlers(dispatcher);
    executor.registerReconcileHandler(dispatcher);
    List<AgentMessages.OpReport> sent = new ArrayList<>();
    executor.resultsSink(sent::addAll);

    CountDownLatch releaseOperation = new CountDownLatch(1);
    driver.acquireBlocker = releaseOperation;
    CompletableFuture<Object> operation =
        dispatchAsync(
            "ACQUIRE",
            JsonRpcRequest.call(
                "slot.acquire",
                Map.of(
                    "operationId",
                    operationId,
                    "slotId",
                    "slot-report-registration-race",
                    "instanceName",
                    "inst-1",
                    "payload",
                    acquirePayload()),
                32L));
    awaitState(operationId, AgentOperationExecutor.ReconcileState.INFLIGHT);

    pauseReconcile.set(true);
    CompletableFuture<JsonRpcResponse> reconciliation =
        CompletableFuture.supplyAsync(
            () ->
                dispatcher.dispatch(
                    JsonRpcRequest.call("agent.reconcileOps", List.of(operationId), 33L)),
            testThreads);
    try {
      assertThat(statusRead.await(5, TimeUnit.SECONDS)).as("对账必须已读到 inflight 并暂停").isTrue();
      pauseReconcile.set(false);
      releaseOperation.countDown();
      operation.get(5, TimeUnit.SECONDS);

      releaseStatusRead.countDown();
      JsonRpcResponse response = reconciliation.get(5, TimeUnit.SECONDS);
      assertThat(response.error()).isNull();
      JsonNode reports = MAPPER.valueToTree(response.result());
      assertThat(reportOf(reports, operationId).get("state").asString()).isEqualTo("inflight");
      assertThat(sent).as("完成插入到状态读取与补报登记之间，仍必须恰好补报一次").hasSize(1);
      assertThat(sent.get(0).operationId()).isEqualTo(operationId);
      assertThat(sent.get(0).state()).isEqualTo("completed");
      assertThat(sent.get(0).outcome()).isEqualTo("SUCCEEDED");

      dispatcher.dispatch(JsonRpcRequest.call("agent.reconcileOps", List.of(operationId), 34L));
      assertThat(sent).as("重复对账已完成 op 不得再次补报").hasSize(1);
    } finally {
      releaseOperation.countDown();
      releaseStatusRead.countDown();
    }
  }

  @Test
  void reconcileRegistrationIsClearedForTerminalAndUnknownStates() throws Exception {
    executor.registerReconcileHandler(dispatcher);
    dispatch("slot.deprovision", "op-registration-done", "slot-registration-done", shellPayload());
    Field inflightReportedField = AgentOperationExecutor.class.getDeclaredField("inflightReported");
    inflightReportedField.setAccessible(true);
    Map<?, ?> inflightReported = (Map<?, ?>) inflightReportedField.get(executor);

    for (int attempt = 0; attempt < 2; attempt++) {
      JsonRpcResponse response =
          dispatcher.dispatch(
              JsonRpcRequest.call(
                  "agent.reconcileOps",
                  List.of("op-registration-done", "op-registration-never"),
                  35L));
      assertThat(response.error()).isNull();
      JsonNode reports = MAPPER.valueToTree(response.result());
      assertThat(reportOf(reports, "op-registration-done").get("state").asString())
          .isEqualTo("completed");
      assertThat(reportOf(reports, "op-registration-never").get("state").asString())
          .isEqualTo("notReceived");
      assertThat(inflightReported).as("终态和未收到分支都必须清掉预登记").isEmpty();
    }
  }

  @Test
  void concurrentTerminalReconcileDoesNotClearAnotherInflightRegistration() throws Exception {
    String operationId = "op-concurrent-reconcile";
    CountDownLatch unknownStatusRead = new CountDownLatch(1);
    CountDownLatch releaseUnknownStatusRead = new CountDownLatch(1);
    AtomicBoolean pauseUnknownReconcile = new AtomicBoolean(true);
    executor =
        new AgentOperationExecutor(
            catalog(),
            new DefaultAgentKernel(stripes, new AgentDriverRegistry(List.of(driver))),
            new AgentSpecModules(List.of(new TestSpecModule())),
            snapshotStore,
            MAPPER,
            stripes,
            JsonRpcMessageLimits.DEFAULT_MAX_MESSAGE_BYTES) {
          @Override
          public ReconcileReport reconcileReport(String requestedOperationId) {
            ReconcileReport report = super.reconcileReport(requestedOperationId);
            if (operationId.equals(requestedOperationId) && pauseUnknownReconcile.get()) {
              unknownStatusRead.countDown();
              awaitLatch(releaseUnknownStatusRead);
            }
            return report;
          }
        };
    dispatcher = new JsonRpcDispatcher();
    executor.registerSlotHandlers(dispatcher);
    executor.registerReconcileHandler(dispatcher);
    List<AgentMessages.OpReport> sent = new ArrayList<>();
    executor.resultsSink(sent::addAll);

    CompletableFuture<JsonRpcResponse> unknownReconciliation =
        CompletableFuture.supplyAsync(
            () ->
                dispatcher.dispatch(
                    JsonRpcRequest.call("agent.reconcileOps", List.of(operationId), 36L)),
            testThreads);
    try {
      assertThat(unknownStatusRead.await(5, TimeUnit.SECONDS)).as("首次对账必须已读到 notReceived").isTrue();
      pauseUnknownReconcile.set(false);

      CountDownLatch releaseOperation = new CountDownLatch(1);
      driver.acquireBlocker = releaseOperation;
      CompletableFuture<Object> operation =
          dispatchAsync(
              "ACQUIRE",
              JsonRpcRequest.call(
                  "slot.acquire",
                  Map.of(
                      "operationId",
                      operationId,
                      "slotId",
                      "slot-concurrent-reconcile",
                      "instanceName",
                      "inst-1",
                      "payload",
                      acquirePayload()),
                  37L));
      awaitState(operationId, AgentOperationExecutor.ReconcileState.INFLIGHT);

      JsonRpcResponse inflightResponse =
          dispatcher.dispatch(JsonRpcRequest.call("agent.reconcileOps", List.of(operationId), 38L));
      JsonNode inflightReports = MAPPER.valueToTree(inflightResponse.result());
      assertThat(reportOf(inflightReports, operationId).get("state").asString())
          .isEqualTo("inflight");

      releaseUnknownStatusRead.countDown();
      JsonRpcResponse unknownResponse = unknownReconciliation.get(5, TimeUnit.SECONDS);
      JsonNode unknownReports = MAPPER.valueToTree(unknownResponse.result());
      assertThat(reportOf(unknownReports, operationId).get("state").asString())
          .isEqualTo("notReceived");

      releaseOperation.countDown();
      operation.get(5, TimeUnit.SECONDS);
      assertThat(sent).as("notReceived 的并发清理不得删掉 inflight 登记，完成后必须补报一次").hasSize(1);
      assertThat(sent.get(0).state()).isEqualTo("completed");

      dispatcher.dispatch(JsonRpcRequest.call("agent.reconcileOps", List.of(operationId), 39L));
      assertThat(sent).hasSize(1);
      Field inflightReportedField =
          AgentOperationExecutor.class.getDeclaredField("inflightReported");
      inflightReportedField.setAccessible(true);
      assertThat((Map<?, ?>) inflightReportedField.get(executor)).isEmpty();
    } finally {
      releaseUnknownStatusRead.countDown();
    }
  }

  @Test
  void inflightAskedFailureCompletionReportsWrappedError() throws Exception {
    executor.registerReconcileHandler(dispatcher);
    List<AgentMessages.OpReport> sent = new ArrayList<>();
    executor.resultsSink(sent::addAll);

    CountDownLatch release = new CountDownLatch(1);
    driver.acquireBlocker = release;
    driver.acquireFailure = new BusinessException(SlotErrorCode.SLOT_TTL_EXPIRED, "pg boom");
    CompletableFuture<Object> future =
        dispatchAsync(
            "ACQUIRE",
            JsonRpcRequest.call(
                "slot.acquire",
                Map.of(
                    "operationId", "op-report-f",
                    "slotId", "slot-rf",
                    "instanceName", "inst-1",
                    "payload", acquirePayload()),
                31L));
    awaitState("op-report-f", AgentOperationExecutor.ReconcileState.INFLIGHT);
    dispatcher.dispatch(JsonRpcRequest.call("agent.reconcileOps", List.of("op-report-f"), 15L));

    release.countDown();
    future.get(5, TimeUnit.SECONDS);

    long deadline = System.currentTimeMillis() + 5_000;
    while (sent.isEmpty() && System.currentTimeMillis() < deadline) {
      Thread.sleep(10);
    }
    assertThat(sent).hasSize(1);
    AgentMessages.OpReport report = sent.get(0);
    assertThat(report.outcome()).isEqualTo("FAILED");
    RemoteErrors.ErrorPayload expected = RemoteErrors.fromException(driver.acquireFailure);
    JsonNode error = MAPPER.readTree(report.result()).get("error");
    assertThat(error.get("httpStatus").asInt()).isEqualTo(expected.httpStatus());
    assertThat(error.get("messageKey").asString()).isEqualTo(expected.messageKey());
  }

  @Test
  void drainCompletedReportsReflectsWholeUnconfirmedTable() {
    dispatch("slot.deprovision", "op-drain-1", "slot-d1", shellPayload());
    driver.acquireFailure = new BusinessException(SlotErrorCode.SLOT_TTL_EXPIRED, "pg boom");
    dispatch("slot.acquire", "op-drain-2", "slot-d2", acquirePayload());

    List<AgentMessages.OpReport> reports = executor.drainCompletedReports();

    assertThat(reports).hasSize(2);
    AgentMessages.OpReport succeeded =
        reports.stream()
            .filter(r -> r.operationId().equals("op-drain-1"))
            .findFirst()
            .orElseThrow();
    assertThat(succeeded.state()).isEqualTo("completed");
    assertThat(succeeded.outcome()).isEqualTo("SUCCEEDED");
    assertThat(succeeded.result()).as("void op 的成功结果为 null").isNull();
    AgentMessages.OpReport failed =
        reports.stream()
            .filter(r -> r.operationId().equals("op-drain-2"))
            .findFirst()
            .orElseThrow();
    assertThat(failed.outcome()).isEqualTo("FAILED");
    assertThat(MAPPER.readTree(failed.result()).has("error")).isTrue();

    executor.handleAck("op-drain-1");
    executor.handleAck("op-drain-2");
    assertThat(executor.drainCompletedReports()).isEmpty();
  }

  @Test
  void dispatchRejectsNonObjectParams() {
    JsonRpcResponse response = dispatchRaw("slot.acquire", List.of("unexpected"));

    assertThat(driver.acquireCalls).isEmpty();
    JsonNode error = MAPPER.readTree(resultOf(response).result());
    assertThat(resultOf(response).status()).isEqualTo("FAILED");
    assertThat(error.get("message").asString()).contains("params must be a JSON object");
  }

  @Test
  void dispatchAcceptsObjectPayloadAndReserializes() {
    JsonRpcResponse response =
        dispatchRaw(
            "slot.acquire",
            Map.of(
                "operationId", "op-obj-payload",
                "slotId", "slot-obj",
                "instanceName", "inst-1",
                "payload",
                    Map.of(
                        "category", "testcat",
                        "spec", Map.of("category", "testcat"),
                        "resourceName", "kg-place-1")));

    assertThat(driver.acquireCalls).hasSize(1);
    assertThat(resultOf(response).status()).isEqualTo("SUCCEEDED");
  }

  @Test
  void dispatchRejectsMissingPayload() {
    JsonRpcResponse response =
        dispatchRaw(
            "slot.acquire",
            Map.of("operationId", "op-no-payload", "slotId", "slot-x", "instanceName", "inst-1"));

    assertThat(driver.acquireCalls).isEmpty();
    JsonNode error = MAPPER.readTree(resultOf(response).result());
    assertThat(error.get("message").asString()).contains("payload");
  }

  @Test
  void dispatchRejectsNonStringSlotId() {
    JsonRpcResponse response =
        dispatchRaw(
            "slot.acquire",
            Map.of(
                "operationId",
                "op-num-slot",
                "slotId",
                42,
                "instanceName",
                "inst-1",
                "payload",
                acquirePayload()));

    assertThat(driver.acquireCalls).isEmpty();
    JsonNode error = MAPPER.readTree(resultOf(response).result());
    assertThat(error.get("message").asString()).contains("slotId");
  }

  @Test
  void unknownOperationReportsFailed() throws Exception {

    JsonRpcResponse response =
        (JsonRpcResponse)
            executor.dispatchToStripe(
                "FLY",
                JsonRpcRequest.call(
                    "slot.fly",
                    Map.of(
                        "operationId", "op-fly",
                        "slotId", "slot-fly",
                        "instanceName", "inst-1",
                        "payload", acquirePayload()),
                    21L));
    JsonNode error = MAPPER.readTree(resultOf(response).result());
    assertThat(resultOf(response).status()).isEqualTo("FAILED");
    assertThat(error.get("message").asString()).contains("unknown operation");
  }

  @Test
  void acquireWithoutSpecReportsFailed() {
    JsonRpcResponse response =
        dispatch(
            "slot.acquire",
            "op-no-spec",
            "slot-ns",
            "{\"category\":\"testcat\",\"resourceName\":\"kg-place-1\"}");

    assertThat(driver.acquireCalls).isEmpty();
    JsonNode error = MAPPER.readTree(resultOf(response).result());
    assertThat(error.get("message").asString()).contains("missing spec");
  }

  @Test
  void deprovisionWithoutSpecUsesEmptyShellSpec() {
    JsonRpcResponse response =
        dispatch(
            "slot.deprovision",
            "op-shell-no-spec",
            "slot-shell",
            "{\"category\":\"testcat\",\"resourceName\":\"kg-final\",\"slotUsername\":\"slot-user\"}");

    assertThat(driver.deprovisionCalls).hasSize(1);
    assertThat(driver.deprovisionCalls.get(0).spec().suffix()).isNull();
    assertThat(resultOf(response).status()).isEqualTo("SUCCEEDED");
  }

  @Test
  void provisionWithoutSpecBaseStillSeeds() {
    JsonRpcResponse response =
        dispatch(
            "slot.provision",
            "op-no-spec-base",
            "slot-ps",
            """
            {"category":"testcat","seed":{"category":"testcat"},
             "resourceName":"kg-final","slotUsername":"slot-user","slotPassword":"slot-pass",
             "connection":{"category":"testcat"}}\
            """);

    assertThat(driver.provisionCalls).hasSize(1);
    assertThat(resultOf(response).status()).isEqualTo("SUCCEEDED");
  }

  @Test
  void deprovisionWithoutResourceNameReportsFailed() {
    JsonRpcResponse response =
        dispatch(
            "slot.deprovision",
            "op-no-resource",
            "slot-nr",
            "{\"category\":\"testcat\",\"spec\":{\"category\":\"testcat\"}}");

    assertThat(driver.deprovisionCalls).isEmpty();
    JsonNode error = MAPPER.readTree(resultOf(response).result());
    assertThat(error.get("message").asString()).contains("resourceName");
  }

  @Test
  void provisionAndRestoreWithoutConnectionReportFailed() {
    JsonRpcResponse provisionResponse =
        dispatch(
            "slot.provision",
            "op-no-conn-p",
            "slot-np",
            """
            {"category":"testcat","spec":{"category":"testcat"},"seed":{"category":"testcat"},
             "resourceName":"kg-final","slotUsername":"slot-user","slotPassword":"slot-pass"}\
            """);
    JsonRpcResponse restoreResponse =
        dispatch(
            "slot.restore",
            "op-no-conn-r",
            "slot-nr",
            """
            {"category":"testcat","spec":{"category":"testcat"},
             "resourceName":"kg-final","slotUsername":"slot-user","slotPassword":"slot-pass",
             "snapshotRef":"ref-1","step":"seed"}\
            """);

    assertThat(driver.provisionCalls).isEmpty();
    assertThat(driver.restoreCalls).isEmpty();
    assertThat(driver.restoreSeedCalls).isEmpty();
    assertThat(resultOf(provisionResponse).status()).isEqualTo("FAILED");
    assertThat(MAPPER.readTree(resultOf(provisionResponse).result()).get("message").asString())
        .contains("carries no connection");
    assertThat(resultOf(restoreResponse).status()).isEqualTo("FAILED");
    assertThat(MAPPER.readTree(resultOf(restoreResponse).result()).get("message").asString())
        .contains("carries no connection");
  }

  @Test
  void missingSpecModuleReportsFailed() {
    AgentOperationExecutor stripped =
        new AgentOperationExecutor(
            catalog(),
            new DefaultAgentKernel(stripes, new AgentDriverRegistry(List.of(driver))),
            new AgentSpecModules(List.of()),
            snapshotStore,
            MAPPER,
            stripes,
            JsonRpcMessageLimits.DEFAULT_MAX_MESSAGE_BYTES);
    JsonRpcDispatcher strippedDispatcher = new JsonRpcDispatcher();
    stripped.registerSlotHandlers(strippedDispatcher);

    JsonRpcResponse response =
        strippedDispatcher.dispatch(
            JsonRpcRequest.call(
                "slot.acquire",
                Map.of(
                    "operationId", "op-no-module",
                    "slotId", "slot-nm",
                    "instanceName", "inst-1",
                    "payload", acquirePayload()),
                1L));

    JsonNode error = MAPPER.readTree(resultOf(response).result());
    assertThat(resultOf(response).status()).isEqualTo("FAILED");
    assertThat(error.get("message").asString()).contains("no SpecModule");
  }

  private static JsonNode reportOf(JsonNode reports, String operationId) {
    for (JsonNode report : reports) {
      if (operationId.equals(report.get("operationId").asString())) {
        return report;
      }
    }
    throw new AssertionError("report not found: " + operationId);
  }

  private JsonRpcResponse lastResponse;

  private JsonRpcResponse dispatch(
      String method, String operationId, String slotId, String payload) {
    return dispatchRaw(
        method,
        Map.of(
            "operationId", operationId,
            "slotId", slotId,
            "instanceName", "inst-1",
            "payload", payload));
  }

  private JsonRpcResponse dispatchRaw(String method, Object params) {
    JsonRpcResponse response = dispatcher.dispatch(JsonRpcRequest.call(method, params, 1L));
    lastResponse = response;
    return response;
  }

  private static ResultView resultOf(JsonRpcResponse response) {
    if (response.error() == null) {
      return new ResultView(
          "SUCCEEDED",
          response.result() == null ? null : MAPPER.writeValueAsString(response.result()));
    }
    assertThat(response.error().data())
        .as("FAILED 响应的 error.data 必须是 {httpStatus, messageKey, message} 三元组")
        .isNotNull();
    return new ResultView("FAILED", MAPPER.writeValueAsString(response.error().data()));
  }

  private record ResultView(String status, String result) {}

  private void awaitState(String operationId, AgentOperationExecutor.ReconcileState expected)
      throws InterruptedException {
    long deadline = System.currentTimeMillis() + 5_000;
    while (executor.reconcileReport(operationId).state() != expected
        && System.currentTimeMillis() < deadline) {
      Thread.sleep(10);
    }
    assertThat(executor.reconcileReport(operationId).state()).isEqualTo(expected);
  }

  private LocalAgentInstanceCatalog catalog() {
    AgentInstanceProperties properties = new AgentInstanceProperties();
    AgentInstanceProperties.Instance instance = new AgentInstanceProperties.Instance();
    instance.setName("inst-1");
    instance.setCategory("testcat");
    instance.setEndpoint("inst-1:5432");
    instance.setCapacity(10);
    instance.setAdminUsername("admin");
    instance.setAdminPassword("adminpw");
    properties.setInstances(List.of(instance));
    return new LocalAgentInstanceCatalog(properties);
  }

  private String acquirePayload() {
    return """
    {"category":"testcat","spec":{"category":"testcat"},"resourceName":"kg-place-1"}\
    """;
  }

  private String shellPayload() {
    return """
    {"category":"testcat","spec":{"category":"testcat"},"resourceName":"kg-final",
     "slotUsername":"slot-user"}\
    """;
  }

  @JsonTypeName("testcat")
  static class TestSlotSpec extends SlotSpec {

    @Override
    public String category() {
      return "testcat";
    }

    @Override
    public String resourceName(String slotId) {
      return "kg-test-" + slotId;
    }
  }

  @JsonTypeName("testcat")
  static class TestSeedSpec extends SeedSpec {

    @Override
    public String category() {
      return "testcat";
    }

    @Override
    public int seedEntryCount() {
      return 0;
    }

    @Override
    public boolean isEmpty() {
      return true;
    }
  }

  @JsonTypeName("testcat")
  static class TestConnection extends ResourceConnection {

    @Override
    public String category() {
      return "testcat";
    }
  }

  @JsonTypeName("testcat")
  record TestSeedPayload() implements SeedPayload {}

  static class TestSpecModule implements SpecModule {

    @Override
    public Class<? extends SlotSpec> slotSpecType() {
      return TestSlotSpec.class;
    }

    @Override
    public Class<? extends ResourceConnection> connectionType() {
      return TestConnection.class;
    }

    @Override
    public Map<String, String> urlsOf(ResourceConnection connection, SlotCredentials credentials) {
      return Map.of();
    }

    @Override
    public Class<? extends SeedSpec> seedSpecType() {
      return TestSeedSpec.class;
    }

    @Override
    public Class<? extends SeedPayload> payloadType() {
      return TestSeedPayload.class;
    }

    @Override
    public ShellSpec toShellSpec(SlotSpec spec) {
      return new ShellSpec(
          "test-suffix",
          spec.precreateResource(),
          spec.requestedCredentials(),
          spec.version(),
          null,
          null);
    }

    @Override
    public SeedPayload toSeedPayload(SlotSpec spec) {
      return new TestSeedPayload();
    }

    @Override
    public String description() {
      return "test category";
    }

    @Override
    public String usage() {
      return "test usage";
    }
  }

  static class RecordingDriver implements SlotDriver {

    final List<ShellRequest> acquireCalls = new ArrayList<>();
    final List<ShellRequest> deprovisionCalls = new ArrayList<>();
    final List<ShellRequest> deprovisionPoolCalls = new ArrayList<>();
    final List<ShellRequest> snapshotCalls = new ArrayList<>();
    final List<ShellRequest> restoreCalls = new ArrayList<>();
    final List<RecordedSeedRestore> restoreSeedCalls = new ArrayList<>();
    final List<RecordedAcquireWithSnapshot> acquireWithSnapshotCalls = new ArrayList<>();
    final List<RecordedProvision> provisionCalls = new ArrayList<>();
    final List<Slot> probeHealthCalls = new ArrayList<>();
    final List<RecordedLogsProbe> probeLogsCalls = new ArrayList<>();
    final List<Slot> probeStatsCalls = new ArrayList<>();

    final List<ReconcileCall> reconcileCalls = new ArrayList<>();

    com.wxcount.kailash.sdk.dto.ReconcileResult reconcileResultToReturn =
        new com.wxcount.kailash.sdk.dto.ReconcileResult(
            java.util.Set.of("slot-rec"), java.util.Set.of(), java.util.Set.of(), true);

    ProbeResult.LogsProbe logsProbeResultToReturn;

    record ReconcileCall(InstanceHandle instance, java.util.Collection<Slot> slots) {}

    RuntimeException acquireFailure;
    RuntimeException provisionFailure;
    RuntimeException deprovisionFailure;
    RuntimeException acquireWithSnapshotFailure;
    CountDownLatch acquireBlocker;
    final CountDownLatch acquireStarted = new CountDownLatch(1);
    CountDownLatch provisionBlocker;
    final CountDownLatch provisionStarted = new CountDownLatch(1);

    final CountDownLatch probeHealthStarted = new CountDownLatch(1);

    CountDownLatch probeHealthBlocker;

    boolean acquireReturnsNullCredentials;

    @Override
    public String categoryId() {
      return "testcat";
    }

    @Override
    public com.wxcount.kailash.sdk.dto.ReconcileResult reconcile(
        InstanceHandle instance, java.util.Collection<Slot> slots) {
      reconcileCalls.add(new ReconcileCall(instance, slots));
      return reconcileResultToReturn;
    }

    @Override
    public List<String> supportedVersions() {
      return List.of();
    }

    @Override
    public boolean requiresInstances() {
      return true;
    }

    @Override
    public boolean requiresAdminCredentials() {
      return true;
    }

    @Override
    public int maxCapacity() {
      return 10;
    }

    @Override
    public OptionalInt pickResourceSlot(Collection<String> existingResourceNames) {
      return OptionalInt.empty();
    }

    @Override
    public InstanceHealth probeInstanceHealth(InstanceHandle instance) {
      return InstanceHealth.up("ok");
    }

    @Override
    public AcquireResult acquire(ShellRequest req) {
      acquireCalls.add(req);
      acquireStarted.countDown();
      if (acquireBlocker != null) {
        try {
          assertThat(acquireBlocker.await(30, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
        }
      }
      if (acquireFailure != null) {
        throw acquireFailure;
      }
      SlotCredentials credentials =
          acquireReturnsNullCredentials
              ? null
              : new SlotCredentials("slot-user", "slot-pass", null);
      return new AcquireResult(credentials, "kg-final");
    }

    @Override
    public AcquireResult acquireWithSnapshot(ShellRequest req, SeedPayload payload, String ref) {
      acquireWithSnapshotCalls.add(new RecordedAcquireWithSnapshot(req, payload, ref));
      if (acquireWithSnapshotFailure != null) {
        throw acquireWithSnapshotFailure;
      }
      return new AcquireResult(new SlotCredentials("slot-user", "slot-pass", null), "kg-final");
    }

    @Override
    public void provision(SeedRequest req, SeedPayload payload) {
      provisionCalls.add(new RecordedProvision(req, payload));
      provisionStarted.countDown();
      if (provisionBlocker != null) {
        try {
          assertThat(provisionBlocker.await(10, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
        }
      }
      if (provisionFailure != null) {
        throw provisionFailure;
      }
    }

    @Override
    public void deprovision(ShellRequest req) {
      deprovisionCalls.add(req);
      if (deprovisionFailure != null) {
        throw deprovisionFailure;
      }
    }

    @Override
    public AcquireResult deprovisionPool(ShellRequest req) {
      deprovisionPoolCalls.add(req);
      deprovision(req);
      if (req.poolAction() != PoolAction.RECYCLE) {
        return null;
      }
      return new AcquireResult(
          new SlotCredentials(req.poolNextRole(), req.poolNextPassword(), null),
          req.poolNextSchema(),
          null,
          req.poolResourceId(),
          req.poolGeneration(),
          req.poolAttempt());
    }

    String snapshotRefToReturn = "test-snap-ref";

    @Override
    public String snapshot(ShellRequest req) {
      snapshotCalls.add(req);
      return snapshotRefToReturn;
    }

    @Override
    public void restoreSameNamespace(ShellRequest req, String snapshotRef) {
      restoreCalls.add(req);
    }

    @Override
    public void restoreSameNamespace(SeedRequest req, String snapshotRef) {
      restoreSeedCalls.add(new RecordedSeedRestore(req, snapshotRef));
    }

    @Override
    public void restoreCrossNamespace(ShellRequest req, String snapshotRef) {

    }

    @Override
    public void restoreCrossNamespace(SeedRequest req, String snapshotRef) {

    }

    @Override
    public ProbeResult.HealthProbe probeHealth(Slot slot) {
      probeHealthCalls.add(slot);
      probeHealthStarted.countDown();
      if (probeHealthBlocker != null) {
        try {
          assertThat(probeHealthBlocker.await(10, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
          throw new IllegalStateException("interrupted while awaiting probe blocker", e);
        }
      }
      return new ProbeResult.HealthProbe(
          slot.slotId(), slot.status(), "green", java.time.Instant.now());
    }

    @Override
    public ProbeResult.LogsProbe probeLogs(ShellRequest req, int page, int size, String query) {
      probeLogsCalls.add(new RecordedLogsProbe(req, page, size, query));
      return logsProbeResultToReturn != null
          ? logsProbeResultToReturn
          : new ProbeResult.LogsProbe(req.slotId(), page, size, 0L, List.of());
    }

    @Override
    public ProbeResult.StatsProbe probeStats(Slot slot) {
      probeStatsCalls.add(slot);
      return new ProbeResult.StatsProbe(slot.slotId(), 7L, null, null);
    }

    @Override
    public void prepareInstance(InstanceHandle instance) {

    }
  }

  record RecordedAcquireWithSnapshot(
      ShellRequest request, SeedPayload payload, String snapshotRef) {}

  record RecordedSeedRestore(SeedRequest request, String snapshotRef) {}

  record RecordedProvision(SeedRequest request, SeedPayload payload) {}

  record RecordedLogsProbe(ShellRequest request, int page, int size, String query) {}
}
