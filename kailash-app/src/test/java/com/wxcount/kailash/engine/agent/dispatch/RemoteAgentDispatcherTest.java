/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.dispatch;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.ServiceUnavailableException;
import com.wxcount.kailash.engine.agent.service.AgentOperationService;
import com.wxcount.kailash.plugin.pg.PgConnection;
import com.wxcount.kailash.plugin.pg.PgSlotSpec;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.ProbeResult;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.error.AgentErrorCode;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class RemoteAgentDispatcherTest {

  record StatementsPayload(List<String> statements) implements SeedPayload {}

  private static final String AGENT_ID = "agent-a";

  private AgentOperationService operations;
  private RemoteAgentDispatcher dispatcher;
  private final tools.jackson.databind.ObjectMapper mapper = JsonMapper.builder().build();

  @BeforeEach
  void setUp() {
    operations = mock(AgentOperationService.class);
    dispatcher = new RemoteAgentDispatcher(AGENT_ID, operations, mapper);
  }

  private static InstanceHandle handle() {
    return new InstanceHandle("pg-1", "postgresql", "16.4", "10.0.0.1:5432", null, null, Map.of());
  }

  private static ShellRequest shellRequest() {
    return new ShellRequest(
        "slot-1",
        "kg-abcd1234-0",
        "kg_abcd1234",
        new ShellSpec("kg-abcd1234-0", true, null, "16.4", null, null),
        handle(),

        new PgSlotSpec("kg-abcd1234-0", null, true));
  }

  private static SeedRequest seedRequest() {
    return new SeedRequest(
        "slot-1",
        "kg-abcd1234-0",
        new SlotCredentials("kg_abcd1234", "secret-pw", null),
        new PgConnection("postgresql", "10.0.0.1", 5432, null, null, null),
        handle());
  }

  private static Slot slot() {
    return new Slot(
        "slot-1",
        "postgresql",
        "kg-abcd1234-0",
        new PgConnection("postgresql", "10.0.0.1", 5432, "kailash", null, null),
        null,
        new SlotCredentials("kg_abcd1234", "secret-pw", null),
        SlotStatus.ALLOCATED,
        Instant.parse("2026-12-01T00:00:00Z"),
        null,
        null,
        null,
        new InstanceDescriptor(
            "pg-1",
            "postgresql",
            "16.4",
            "10.0.0.1:5432",
            null,
            true,
            0,
            50,
            AGENT_ID,
            null,
            null));
  }

  private JsonNode capturedPayload() {
    ArgumentCaptor<String> op = ArgumentCaptor.forClass(String.class);
    ArgumentCaptor<String> slotId = ArgumentCaptor.forClass(String.class);
    ArgumentCaptor<String> agentId = ArgumentCaptor.forClass(String.class);
    ArgumentCaptor<String> instanceName = ArgumentCaptor.forClass(String.class);
    ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
    verify(operations, times(1))
        .executeAndAwait(
            op.capture(),
            slotId.capture(),
            agentId.capture(),
            instanceName.capture(),
            payload.capture());
    assertThat(op.getValue()).isNotBlank();
    assertThat(slotId.getValue()).isEqualTo("slot-1");
    assertThat(agentId.getValue()).isEqualTo(AGENT_ID);
    assertThat(instanceName.getValue()).isEqualTo("pg-1");
    return mapper.readTree(payload.getValue());
  }

  @Test
  void acquireSerializesAndDispatches() {
    when(operations.executeAndAwait(
            anyString(), anyString(), anyString(), anyString(), anyString()))
        .thenReturn(
            """
            {"credentials":{"username":"kg_abcd1234","password":"pw"},"resourceName":"kg-abcd1234-0"}
            """);

    AcquireResult out = dispatcher.acquire(shellRequest());

    JsonNode payload = capturedPayload();
    assertThat(payload.path("category").asString()).isEqualTo("postgresql");
    assertThat(payload.path("resourceName").asString()).isEqualTo("kg-abcd1234-0");
    assertThat(payload.path("slotUsername").asString()).isEqualTo("kg_abcd1234");

    assertThat(payload.path("spec").path("category").asString()).isEqualTo("postgresql");
    assertThat(payload.path("spec").path("schemaSuffix").asString()).isEqualTo("kg-abcd1234-0");
    assertThat(payload.path("spec").path("suffix").isMissingNode()).isTrue();
    assertThat(payload.has("credentialGroupId")).isTrue();
    assertThat(payload.get("credentialGroupId").isNull()).isTrue();
    assertThat(payload.path("snapshotRef").isMissingNode()).isTrue();
    assertThat(out.resourceName()).isEqualTo("kg-abcd1234-0");
    assertThat(out.credentials().username()).isEqualTo("kg_abcd1234");
  }

  @Test
  void pooledAcquireSerializesAllPoolFields() {
    when(operations.executeAndAwait(
            anyString(), anyString(), anyString(), anyString(), anyString()))
        .thenReturn("{\"resourceName\":\"kp_next\"}");
    ShellRequest base = shellRequest();
    ShellRequest request =
        new ShellRequest(
            base.slotId(),
            base.resourceName(),
            base.slotUsername(),
            base.spec(),
            base.instance(),
            base.consumerSpec(),
            null,
            null,
            null,
            "pool-resource",
            4L,
            2L,
            "kp_next",
            "kp_role",
            "next-secret",
            null,
            null,
            "req-log",
            "op-log",
            "agent-log",
            true);

    dispatcher.acquire(request);

    JsonNode payload = capturedPayload();
    assertThat(payload.path("poolWorker").asBoolean()).isTrue();
    assertThat(payload.path("poolResourceId").asString()).isEqualTo("pool-resource");
    assertThat(payload.path("poolGeneration").asLong()).isEqualTo(4L);
    assertThat(payload.path("poolAttempt").asLong()).isEqualTo(2L);
    assertThat(payload.path("poolNextSchema").asString()).isEqualTo("kp_next");
    assertThat(payload.path("poolNextRole").asString()).isEqualTo("kp_role");
    assertThat(payload.path("poolNextPassword").asString()).isEqualTo("next-secret");
    assertThat(payload.has("poolAction")).isFalse();
    assertThat(payload.path("requestId").asString()).isEqualTo("req-log");
    assertThat(payload.path("operationId").asString()).isEqualTo("op-log");
    assertThat(payload.path("agentId").asString()).isEqualTo("agent-log");

    assertThat(payload.propertyNames())
        .containsExactlyInAnyOrder(
            "category",
            "spec",
            "resourceName",
            "credentialGroupId",
            "slotUsername",
            "poolResourceId",
            "poolGeneration",
            "poolAttempt",
            "poolNextSchema",
            "poolNextRole",
            "poolNextPassword",
            "poolWorker",
            "tenantId",
            "requestId",
            "operationId",
            "agentId");
  }

  @Test
  void strictMapperReadsRealPooledAcquireResultAndPreservesIdentity() {
    JsonMapper strictMapper =
        JsonMapper.builder()
            .registerSubtypes(PgConnection.class)
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();
    RemoteAgentDispatcher strictDispatcher =
        new RemoteAgentDispatcher(AGENT_ID, operations, strictMapper);
    AcquireResult expected =
        new AcquireResult(
            new SlotCredentials("kp_role", "secret", null),
            "kp_next",
            new PgConnection("jdbc", "pg", 5432, "test", "kp_next,public", Map.of()),
            "pool-resource",
            4L,
            2L);
    when(operations.executeAndAwait(
            anyString(), anyString(), anyString(), anyString(), anyString()))
        .thenReturn(strictMapper.writeValueAsString(expected));

    AcquireResult result = strictDispatcher.acquire(shellRequest());

    assertThat(result.resourceName()).isEqualTo("kp_next");
    assertThat(result.credentials().username()).isEqualTo("kp_role");
    assertThat(result.connection()).isInstanceOf(PgConnection.class);
    assertThat(result.poolResourceId()).isEqualTo("pool-resource");
    assertThat(result.poolGeneration()).isEqualTo(4L);
    assertThat(result.poolAttempt()).isEqualTo(2L);
  }

  @Test
  void acquireSerializesNonNullCredentialGroupId() {
    when(operations.executeAndAwait(
            anyString(), anyString(), anyString(), anyString(), anyString()))
        .thenReturn("{\"resourceName\":\"kg-abcd1234-0\"}");
    ShellRequest base = shellRequest();
    ShellRequest req =
        new ShellRequest(
            base.slotId(),
            base.resourceName(),
            base.slotUsername(),
            base.spec(),
            base.instance(),
            base.consumerSpec(),
            null,
            77L);

    dispatcher.acquire(req);

    JsonNode payload = capturedPayload();
    assertThat(payload.get("credentialGroupId").asLong()).isEqualTo(77L);
  }

  @Test
  void acquireWithSnapshotCarriesSnapshotRefForRestoreTier() {
    when(operations.executeAndAwait(
            anyString(), anyString(), anyString(), anyString(), anyString()))
        .thenReturn("{\"resourceName\":\"kg-abcd1234-0\"}");

    dispatcher.acquireWithSnapshot(shellRequest(), new StatementsPayload(List.of("S1")), "snap-1");

    ArgumentCaptor<String> op = ArgumentCaptor.forClass(String.class);
    ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
    verify(operations)
        .executeAndAwait(op.capture(), anyString(), anyString(), anyString(), payload.capture());
    assertThat(op.getValue()).isEqualTo("ACQUIRE");
    JsonNode node = mapper.readTree(payload.getValue());
    assertThat(node.path("snapshotRef").asString()).isEqualTo("snap-1");
  }

  @Test
  void remoteDispatcherDoesNotDeclareInlineSeedProvision() {
    assertThat(dispatcher.performsInlineSeedProvision())
        .as("the engine sends a separate PROVISION after persisting the acquired resource name")
        .isFalse();
  }

  @Test
  void pooledAndMalformedResultsFailFastOrReturnNull() {
    when(operations.executeAndAwait(
            anyString(), anyString(), anyString(), anyString(), anyString()))
        .thenReturn(" ", "{\"snapshotRef\":1}");
    ShellRequest pooled =
        new ShellRequest(
            "slot-pool",
            "kp_old",
            "kp_role",
            null,
            handle(),
            null,
            null,
            null,
            com.wxcount.kailash.sdk.dto.PoolAction.RECYCLE,
            "pool-1",
            1L,
            1L,
            "kp_next",
            "kp_next_role",
            "secret",
            null,
            null);
    assertThatThrownBy(() -> dispatcher.deprovision(pooled))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("must use deprovisionPool");
    assertThat(dispatcher.deprovisionPool(pooled)).isNull();
    assertThatThrownBy(() -> dispatcher.snapshot(shellRequest()))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("missing string snapshotRef");
  }

  @Test
  void payloadAndProbeGuardsCoverMissingCredentialsConnectionAndInstance() {
    SeedRequest noCredentials = new SeedRequest("slot-null", "res", null, null, handle());
    dispatcher.provision(noCredentials, new StatementsPayload(List.of("select 1")));
    SeedRequest token =
        new SeedRequest(
            "slot-token", "res", new SlotCredentials(null, null, "token-1"), null, handle());
    dispatcher.provision(token, new StatementsPayload(List.of("select 1")));

    Slot noInstance =
        new Slot(
            "slot-no-inst",
            "postgresql",
            "res",
            null,
            null,
            null,
            SlotStatus.ALLOCATED,
            null,
            null,
            null,
            null,
            null);
    assertThatThrownBy(() -> dispatcher.probeHealth(noInstance))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("without an instance descriptor");
  }

  @Test
  void snapshotDeserializesRef() {
    when(operations.executeAndAwait(
            anyString(), anyString(), anyString(), anyString(), anyString()))
        .thenReturn("{\"snapshotRef\":\"snap-1\",\"sizeBytes\":123}");

    String ref = dispatcher.snapshot(shellRequest());

    assertThat(ref).isEqualTo("snap-1");
    JsonNode payload = capturedPayload();
    assertThat(payload.path("category").asString()).isEqualTo("postgresql");
    assertThat(payload.path("resourceName").asString()).isEqualTo("kg-abcd1234-0");
  }

  @Test
  void provisionSerializesSeedAndSlotSecrets() {
    dispatcher.provision(seedRequest(), new StatementsPayload(List.of("INSERT 1", "INSERT 2")));

    JsonNode payload = capturedPayload();
    assertThat(payload.path("slotUsername").asString()).isEqualTo("kg_abcd1234");
    assertThat(payload.path("slotPassword").asString()).isEqualTo("secret-pw");
    assertThat(payload.path("connection").path("category").asString()).isEqualTo("postgresql");
    assertThat(payload.path("connection").path("host").asString()).isEqualTo("10.0.0.1");
    assertThat(payload.path("connection").path("port").asInt()).isEqualTo(5432);
    assertThat(payload.path("seed").path("statements"))
        .isEqualTo(mapper.valueToTree(List.of("INSERT 1", "INSERT 2")));
  }

  @Test
  void pooledProvisionSerializesPoolIdentity() {
    SeedRequest base = seedRequest();
    SeedRequest request =
        new SeedRequest(
            base.slotId(),
            base.resourceName(),
            base.slotCredentials(),
            base.connection(),
            base.instance(),
            base.tenantId(),
            "pool-resource",
            4L,
            2L);

    dispatcher.provision(request, new StatementsPayload(List.of("INSERT 1")));

    JsonNode payload = capturedPayload();
    assertThat(payload.path("poolResourceId").asString()).isEqualTo("pool-resource");
    assertThat(payload.path("poolGeneration").asLong()).isEqualTo(4L);
    assertThat(payload.path("poolAttempt").asLong()).isEqualTo(2L);
  }

  @Test
  void deprovisionDispatchesShellPayload() {
    dispatcher.deprovision(shellRequest());

    ArgumentCaptor<String> op = ArgumentCaptor.forClass(String.class);
    ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
    verify(operations)
        .executeAndAwait(op.capture(), anyString(), anyString(), anyString(), payload.capture());
    assertThat(op.getValue()).isEqualTo("DEPROVISION");
    JsonNode node = mapper.readTree(payload.getValue());
    assertThat(node.path("category").asString()).isEqualTo("postgresql");
    assertThat(node.path("resourceName").asString()).isEqualTo("kg-abcd1234-0");
    assertThat(node.path("slotUsername").asString()).isEqualTo("kg_abcd1234");
  }

  @Test
  void restoreSeedRejectsAnyPoolIdentityBeforeDispatch() {
    SeedRequest base = seedRequest();
    List<SeedRequest> requests =
        List.of(
            pooledSeed(base, "pool-restore", null, null),
            pooledSeed(base, null, 4L, null),
            pooledSeed(base, null, null, 2L));

    for (SeedRequest request : requests) {
      assertThatThrownBy(() -> dispatcher.restoreSameNamespace(request, "snap-1"))
          .isInstanceOf(BadRequestException.class)
          .hasMessageContaining("RESTORE(seed) does not support pool identity");
    }
    verifyNoInteractions(operations);
  }

  private static SeedRequest pooledSeed(
      SeedRequest base, String resourceId, Long generation, Long attempt) {
    return new SeedRequest(
        base.slotId(),
        base.resourceName(),
        base.slotCredentials(),
        base.connection(),
        base.instance(),
        base.tenantId(),
        resourceId,
        generation,
        attempt);
  }

  @Test
  void restoreDispatchesTwoOps() {
    dispatcher.restoreSameNamespace(shellRequest(), "snap-1");
    dispatcher.restoreSameNamespace(seedRequest(), "snap-1");

    ArgumentCaptor<String> op = ArgumentCaptor.forClass(String.class);
    ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
    verify(operations, times(2))
        .executeAndAwait(op.capture(), anyString(), anyString(), anyString(), payload.capture());
    assertThat(op.getAllValues()).containsExactly("RESTORE", "RESTORE");

    JsonNode shellStep = mapper.readTree(payload.getAllValues().get(0));
    assertThat(shellStep.path("snapshotRef").asString()).isEqualTo("snap-1");
    assertThat(shellStep.path("step").asString()).isEqualTo("shell");
    assertThat(shellStep.path("slotPassword").isMissingNode()).isTrue();
    assertThat(shellStep.path("spec").path("category").asString()).isEqualTo("postgresql");
    assertThat(shellStep.path("spec").path("schemaSuffix").asString()).isEqualTo("kg-abcd1234-0");

    JsonNode seedStep = mapper.readTree(payload.getAllValues().get(1));
    assertThat(seedStep.path("snapshotRef").asString()).isEqualTo("snap-1");
    assertThat(seedStep.path("step").asString()).isEqualTo("seed");
    assertThat(seedStep.path("slotPassword").asString()).isEqualTo("secret-pw");
    assertThat(seedStep.path("connection").path("category").asString()).isEqualTo("postgresql");
    assertThat(seedStep.path("connection").path("host").asString()).isEqualTo("10.0.0.1");
    assertThat(seedStep.path("connection").path("port").asInt()).isEqualTo(5432);
  }

  @Test
  void probeOperationsDispatchWithProbeOps() {
    when(operations.executeAndAwait(
            anyString(), anyString(), anyString(), anyString(), anyString()))
        .thenReturn(
            "{\"slotId\":\"slot-1\",\"status\":\"ALLOCATED\",\"healthDetail\":\"green\",\"probedAt\":\"2026-11-21T10:00:00Z\"}",
            "{\"slotId\":\"slot-1\",\"page\":0,\"size\":20,\"total\":1,\"entries\":[{\"message\":\"m\"}]}",
            "{\"slotId\":\"slot-1\",\"docCount\":7,\"sizeBytes\":\"1.2mb\",\"extra\":{\"k\":\"v\"}}");

    ProbeResult.HealthProbe health = dispatcher.probeHealth(slot());
    ProbeResult.LogsProbe logs = dispatcher.probeLogs(shellRequest(), 0, 20, "err");
    ProbeResult.StatsProbe stats = dispatcher.probeStats(slot());

    ArgumentCaptor<String> op = ArgumentCaptor.forClass(String.class);
    verify(operations, times(3))
        .executeAndAwait(op.capture(), anyString(), anyString(), anyString(), anyString());
    assertThat(op.getAllValues()).containsExactly("PROBE_HEALTH", "PROBE_LOGS", "PROBE_STATS");

    assertThat(health.slotId()).isEqualTo("slot-1");
    assertThat(health.healthDetail()).isEqualTo("green");
    assertThat(logs.total()).isEqualTo(1);
    assertThat(logs.entries()).hasSize(1);
    assertThat(stats.docCount()).isEqualTo(7);
    assertThat(stats.sizeBytes()).isEqualTo("1.2mb");
  }

  @Test
  void probeLogsParamsSerialized() {
    when(operations.executeAndAwait(
            anyString(), anyString(), anyString(), anyString(), anyString()))
        .thenReturn("{\"slotId\":\"slot-1\",\"page\":2,\"size\":50,\"total\":0,\"entries\":[]}");

    dispatcher.probeLogs(shellRequest(), 2, 50, "timeout");

    JsonNode payload = capturedPayload();
    assertThat(payload.path("page").asInt()).isEqualTo(2);
    assertThat(payload.path("size").asInt()).isEqualTo(50);
    assertThat(payload.path("query").asString()).isEqualTo("timeout");
    assertThat(payload.path("resourceName").asString()).isEqualTo("kg-abcd1234-0");
  }

  @Test
  void staticMetadataAndCrossNamespaceThrowInternalError() {
    String expected = "static metadata not available on dispatcher; read from instance registry";
    assertThatThrownBy(dispatcher::categoryId)
        .isInstanceOf(InternalErrorException.class)
        .hasMessage(expected);
    assertThatThrownBy(dispatcher::supportedVersions)
        .isInstanceOf(InternalErrorException.class)
        .hasMessage(expected);
    assertThatThrownBy(dispatcher::requiresInstances)
        .isInstanceOf(InternalErrorException.class)
        .hasMessage(expected);
    assertThatThrownBy(dispatcher::requiresAdminCredentials)
        .isInstanceOf(InternalErrorException.class)
        .hasMessage(expected);
    assertThatThrownBy(dispatcher::maxCapacity)
        .isInstanceOf(InternalErrorException.class)
        .hasMessage(expected);
    assertThatThrownBy(() -> dispatcher.pickResourceSlot(List.of()))
        .isInstanceOf(InternalErrorException.class)
        .hasMessage(expected);
    assertThatThrownBy(() -> dispatcher.probeInstanceHealth(handle()))
        .isInstanceOf(InternalErrorException.class)
        .hasMessage(expected);
    assertThatThrownBy(() -> dispatcher.prepareInstance(handle()))
        .isInstanceOf(InternalErrorException.class)
        .hasMessage(expected);
    assertThatThrownBy(() -> dispatcher.restoreCrossNamespace(shellRequest(), "snap-1"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessage(expected);
    assertThatThrownBy(() -> dispatcher.restoreCrossNamespace(seedRequest(), "snap-1"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessage(expected);
  }

  @Test
  void failFastWhenNoConnection() {
    ServiceUnavailableException disconnected =
        new ServiceUnavailableException(
            AgentErrorCode.DISCONNECTED, "agent not connected: agent-a");
    when(operations.executeAndAwait(
            anyString(), anyString(), anyString(), anyString(), anyString()))
        .thenThrow(disconnected);

    assertThatThrownBy(() -> dispatcher.acquire(shellRequest())).isSameAs(disconnected);
    verify(operations, times(1))
        .executeAndAwait(anyString(), anyString(), anyString(), anyString(), anyString());
  }

  @Test
  void reconcileDispatchesInstructionAndDeserializesResult() {
    when(operations.executeAndAwait(
            anyString(), anyString(), anyString(), anyString(), anyString()))
        .thenReturn(
            "{\"missingResourceSlotIds\":[\"slot-9\"],\"deletedRouteSlotIds\":[],"
                + "\"deletedAclUsernames\":[\"slot-orphan\"],\"helperUserRestored\":true}");

    com.wxcount.kailash.sdk.dto.ReconcileResult out =
        dispatcher.reconcile(handle(), java.util.List.of(slot()));

    ArgumentCaptor<String> op = ArgumentCaptor.forClass(String.class);
    ArgumentCaptor<String> slotId = ArgumentCaptor.forClass(String.class);
    ArgumentCaptor<String> instanceName = ArgumentCaptor.forClass(String.class);
    ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
    verify(operations, times(1))
        .executeAndAwait(
            op.capture(),
            slotId.capture(),
            eq(AGENT_ID),
            instanceName.capture(),
            payload.capture());
    assertThat(op.getValue()).isEqualTo("RECONCILE");
    assertThat(slotId.getValue()).isEqualTo("pg-1");
    assertThat(instanceName.getValue()).isEqualTo("pg-1");
    JsonNode node = mapper.readTree(payload.getValue());
    assertThat(node.get("category").asString()).isEqualTo("postgresql");
    assertThat(node.get("slots").isArray()).isTrue();
    assertThat(node.get("slots").size()).isEqualTo(1);
    assertThat(node.get("slots").get(0).get("slotId").asString()).isEqualTo("slot-1");
    assertThat(out.missingResourceSlotIds()).containsExactly("slot-9");
    assertThat(out.helperUserRestored()).isTrue();
  }

  @Test
  void fiveLifecyclePayloadsCarryTenantIdAndProbesOmitIt() {
    ShellRequest tenantShell =
        new ShellRequest(
            "slot-1",
            "kg-abcd1234-0",
            "kg_abcd1234",
            new ShellSpec("kg-abcd1234-0", true, null, "16.4", null, null),
            handle(),
            new PgSlotSpec("kg-abcd1234-0", null, true),
            "tenant-alpha");
    SeedRequest tenantSeed =
        new SeedRequest(
            "slot-1",
            "kg-abcd1234-0",
            new SlotCredentials("kg_abcd1234", "secret-pw", null),
            new PgConnection("postgresql", "10.0.0.1", 5432, null, null, null),
            handle(),
            "tenant-alpha");

    when(operations.executeAndAwait(
            anyString(), anyString(), anyString(), anyString(), anyString()))
        .thenReturn(
            "{\"credentials\":{\"username\":\"kg_abcd1234\",\"password\":\"pw\"},\"resourceName\":\"kg-abcd1234-0\"}",
            null,
            null,
            "{\"snapshotRef\":\"snap-1\",\"sizeBytes\":10}",
            null,
            null,
            "{\"credentials\":{\"username\":\"kg_abcd1234\",\"password\":\"pw\"},\"resourceName\":\"kg-abcd1234-0\"}",
            "{\"slotId\":\"slot-1\",\"status\":\"ALLOCATED\",\"healthDetail\":\"green\",\"probedAt\":\"2026-12-01T10:00:00Z\"}",
            "{\"slotId\":\"slot-1\",\"page\":0,\"size\":10,\"total\":0,\"entries\":[]}",
            "{\"slotId\":\"slot-1\",\"docCount\":0,\"sizeBytes\":\"0b\",\"extra\":{}}");

    dispatcher.acquire(tenantShell);
    dispatcher.provision(tenantSeed, new StatementsPayload(List.of("SELECT 1")));
    dispatcher.deprovision(tenantShell);
    dispatcher.snapshot(tenantShell);
    dispatcher.restoreSameNamespace(tenantShell, "snap-1");
    dispatcher.restoreSameNamespace(tenantSeed, "snap-1");

    dispatcher.acquire(shellRequest());

    dispatcher.probeHealth(slot());
    dispatcher.probeLogs(tenantShell, 0, 10, null);
    dispatcher.probeStats(slot());

    ArgumentCaptor<String> payloadCaptor = ArgumentCaptor.forClass(String.class);
    verify(operations, times(10))
        .executeAndAwait(
            anyString(), anyString(), anyString(), anyString(), payloadCaptor.capture());
    List<String> payloads = payloadCaptor.getAllValues();
    for (int i = 0; i < 6; i++) {
      JsonNode node = mapper.readTree(payloads.get(i));
      assertThat(node.has("tenantId")).as("op #" + i + " must have tenantId key").isTrue();
      assertThat(node.get("tenantId").asString()).isEqualTo("tenant-alpha");
    }

    JsonNode rootAcquire = mapper.readTree(payloads.get(6));
    assertThat(rootAcquire.has("tenantId")).isTrue();
    assertThat(rootAcquire.get("tenantId").isNull()).isTrue();

    for (int i = 7; i < 10; i++) {
      JsonNode probeNode = mapper.readTree(payloads.get(i));
      assertThat(probeNode.has("tenantId"))
          .as("probe #" + i + " must not carry tenantId")
          .isFalse();
      if (i == 7 || i == 9) {
        assertThat(probeNode.path("connection").path("category").asString())
            .as("probe payload must carry the persisted connection")
            .isEqualTo("postgresql");
      }
    }
  }
}
