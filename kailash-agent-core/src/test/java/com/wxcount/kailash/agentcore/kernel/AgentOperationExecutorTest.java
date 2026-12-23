/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agentcore.kernel;

import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.common.exception.BusinessException;
import com.wxcount.ijsonrpc.JsonRpcDispatcher;
import com.wxcount.ijsonrpc.JsonRpcMessageLimits;
import com.wxcount.ijsonrpc.JsonRpcRequest;
import com.wxcount.ijsonrpc.JsonRpcResponse;
import com.wxcount.kailash.agentcore.contract.AgentMessages;
import com.wxcount.kailash.cdprelay.remote.RemoteErrors;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.InstanceHealth;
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
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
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

    assertThat(req.spec().suffix()).isEqualTo("test-suffix");

    assertThat(req.instance().name()).isEqualTo("inst-1");
    assertThat(req.instance().adminCredentials().username()).isEqualTo("admin");

    assertThat(driver.provisionCalls).hasSize(1);
    SeedRequest seedReq = driver.provisionCalls.get(0).request();
    assertThat(seedReq.resourceName()).isEqualTo("kg-final");
    assertThat(seedReq.slotCredentials().username()).isEqualTo("slot-user");

    assertThat(seedReq.connection()).isNull();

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
  void acquireAndDeprovisionForwardTenantIdFromPayload() {
    dispatch(
        "slot.acquire",
        "op-tenant-acq",
        "slot-t1",
        """
        {"category":"testcat","spec":{"category":"testcat"},"resourceName":"kg-place-t1","tenantId":"tenant-x"}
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
    assertThat(resultOf(response).status()).isEqualTo("SUCCEEDED");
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
  void acquireInlineProvisionUsesDriverWrittenConnection() {
    driver.acquireConnectionToReturn = new TestConnection();

    dispatch("slot.acquire", "op-ep", "slot-ep", acquirePayload());

    assertThat(driver.provisionCalls).hasSize(1);
    assertThat(driver.provisionCalls.get(0).request().connection())
        .isInstanceOf(TestConnection.class);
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
    CountDownLatch acquireBlocker;

    final CountDownLatch probeHealthStarted = new CountDownLatch(1);

    CountDownLatch probeHealthBlocker;

    TestConnection acquireConnectionToReturn;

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
      if (acquireBlocker != null) {
        try {
          assertThat(acquireBlocker.await(10, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
        }
      }
      if (acquireFailure != null) {
        throw acquireFailure;
      }
      return acquireConnectionToReturn == null
          ? new AcquireResult(new SlotCredentials("slot-user", "slot-pass", null), "kg-final")
          : new AcquireResult(
              new SlotCredentials("slot-user", "slot-pass", null),
              "kg-final",
              acquireConnectionToReturn);
    }

    @Override
    public AcquireResult acquireWithSnapshot(ShellRequest req, SeedPayload payload, String ref) {
      acquireWithSnapshotCalls.add(new RecordedAcquireWithSnapshot(req, payload, ref));
      return new AcquireResult(new SlotCredentials("slot-user", "slot-pass", null), "kg-final");
    }

    @Override
    public void provision(SeedRequest req, SeedPayload payload) {
      provisionCalls.add(new RecordedProvision(req, payload));
    }

    @Override
    public void deprovision(ShellRequest req) {
      deprovisionCalls.add(req);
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
