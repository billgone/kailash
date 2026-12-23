/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agent.execute;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.ServiceUnavailableException;
import com.wxcount.ijsonrpc.JsonRpcClient;
import com.wxcount.kailash.agentcore.contract.AgentMessages;
import com.wxcount.kailash.agentcore.kernel.AgentDriverRegistry;
import com.wxcount.kailash.agentcore.kernel.AgentInstanceProperties;
import com.wxcount.kailash.agentcore.kernel.AgentInstanceProperties.Instance;
import com.wxcount.kailash.agentcore.kernel.AgentOperationExecutor;
import com.wxcount.kailash.agentcore.kernel.LocalAgentInstanceCatalog;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.InstanceHealth;
import com.wxcount.kailash.sdk.dto.ProbeResult;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import java.net.URI;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.OptionalInt;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentConnectionRunnerTest {

  private static final URI EXPECTED_WS_URI =
      URI.create("ws://cp:18080/api/internal/dataplane/agent-ws");

  private AgentInstanceProperties properties;
  private ProbeDriver driver;
  private FakeTokenClient tokenClient;
  private JsonRpcClient client;
  private AgentOperationExecutor executor;
  private AgentConnectionRunner runner;

  @BeforeEach
  void setUp() {
    properties = new AgentInstanceProperties();
    properties.setControlPlaneUrl("http://cp:18080/");
    properties.setUsername("agent-1");
    properties.setPassword("pw");
    properties.setHeartbeatInterval(Duration.ofSeconds(10));
    properties.getSnapshot().setDir(java.nio.file.Path.of(System.getProperty("java.io.tmpdir")));
    properties.setInstances(List.of(instance("inst-1", "testcat")));
    driver = new ProbeDriver();
    tokenClient = new FakeTokenClient("tok-1");
    client = mock(JsonRpcClient.class);
    executor = mock(AgentOperationExecutor.class);

    when(executor.drainCompletedReports()).thenReturn(java.util.List.of());
    runner = newRunner();
  }

  @AfterEach
  void tearDown() {
    runner.destroy();
  }

  @Test
  void runConnectsWithBearerTokenAndWiresCallbacks() throws Exception {
    runner.run(null);

    verify(client).connect(EXPECTED_WS_URI, "Bearer tok-1");

    @SuppressWarnings("unchecked")
    ArgumentCaptor<Consumer<String>> ackCaptor = ArgumentCaptor.forClass(Consumer.class);
    verify(client).onAck(ackCaptor.capture());
    ackCaptor.getValue().accept("op-1");
    verify(executor).handleAck("op-1");

    ArgumentCaptor<Runnable> connectedCaptor = ArgumentCaptor.forClass(Runnable.class);
    verify(client).onConnected(connectedCaptor.capture());
    connectedCaptor.getValue().run();
    verify(client).notify(eq("agent.register"), any());
  }

  @Test
  void runFailsFastWhenLoginFails() throws Exception {
    tokenClient.failure =
        new ServiceUnavailableException(KailashErrorCode.SERVICE_UNAVAILABLE, "control plane down");

    assertThatThrownBy(() -> runner.run(null)).isInstanceOf(ServiceUnavailableException.class);
    verify(client, never()).connect(any(), any());
  }

  @Test
  void runFailsFastWhenDriverDeclarationValidationFails() {
    driver.declarationFailure =
        new BadRequestException(KailashErrorCode.INVALID_ARGUMENT, "invalid endpoint shape");

    assertThatThrownBy(() -> runner.run(null))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("invalid endpoint shape");
    verify(client, never()).connect(any(), any());

    verify(client, never()).notify(eq("agent.register"), any());

  }

  @Test
  void runSkipsDeclarationValidationWhenDriverMissing() {
    properties.setInstances(List.of(instance("inst-x", "nosuchcat")));
    runner = newRunner();

    runner.run(null);

    verify(client).connect(EXPECTED_WS_URI, "Bearer tok-1");
  }

  @Test
  void runFailsFastWhenInstancePreparationFails() {
    driver.preparationFailure =
        new BadRequestException(
            KailashErrorCode.INVALID_ARGUMENT, "instance pg-1 does not provide extension");

    assertThatThrownBy(() -> runner.run(null))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("does not provide extension");
    verify(client, never()).connect(any(), any());

    verify(client, never()).notify(eq("agent.register"), any());

  }

  @Test
  void runPreparesEachDeclaredInstanceExactlyOnce() throws Exception {
    runner.run(null);

    assertThat(driver.preparedInstances).containsExactly("inst-1");
    verify(client).connect(EXPECTED_WS_URI, "Bearer tok-1");
  }

  @Test
  void runSkipsPreparationWhenDriverMissing() {
    properties.setInstances(List.of(instance("inst-x", "nosuchcat")));
    runner = newRunner();

    runner.run(null);

    assertThat(driver.preparedInstances).isEmpty();
    verify(client).connect(EXPECTED_WS_URI, "Bearer tok-1");
  }

  @Test
  void onConnectedResendsRegisterWithDeclaredInstances() {
    driver.versions = List.of("17", "16");
    runner.onConnected();

    ArgumentCaptor<Object> params = ArgumentCaptor.forClass(Object.class);
    verify(client).notify(eq("agent.register"), params.capture());
    AgentMessages.RegisterRequest request = (AgentMessages.RegisterRequest) params.getValue();
    assertThat(request.instances()).hasSize(1);
    assertThat(request.instances().get(0).name()).isEqualTo("inst-1");
    assertThat(request.instances().get(0).category()).isEqualTo("testcat");
    assertThat(request.instances().get(0).capacity()).isEqualTo(5);
    assertThat(request.instances().get(0).supportedVersions())
        .as("register carries the local driver's static version metadata (design §4)")
        .containsExactly("17", "16");
  }

  @Test
  void onConnectedReportsNullSupportedVersionsWhenDriverMissing() {
    properties.setInstances(List.of(instance("inst-x", "nosuchcat")));
    runner.onConnected();

    ArgumentCaptor<Object> params = ArgumentCaptor.forClass(Object.class);
    verify(client).notify(eq("agent.register"), params.capture());
    AgentMessages.RegisterRequest request = (AgentMessages.RegisterRequest) params.getValue();
    assertThat(request.instances().get(0).supportedVersions()).isNull();
  }

  @Test
  void onConnectedReportsUnconfirmedResultsAfterRegister() {
    List<AgentMessages.OpReport> unconfirmed =
        List.of(new AgentMessages.OpReport("op-1", "completed", "SUCCEEDED", "{\"ok\":true}"));
    when(executor.drainCompletedReports()).thenReturn(unconfirmed);

    runner.onConnected();

    var inOrder = org.mockito.Mockito.inOrder(client);
    inOrder.verify(client).notify(eq("agent.register"), any());
    inOrder.verify(client).notify("agent.results", unconfirmed);
  }

  @Test
  void onConnectedSkipsResultsNotifyWhenTableEmpty() {
    runner.onConnected();

    verify(client).notify(eq("agent.register"), any());
    verify(client, never()).notify(eq("agent.results"), any());
  }

  @Test
  void resultsSinkWiredToAgentResultsNotify() {
    @SuppressWarnings("unchecked")
    ArgumentCaptor<Consumer<List<AgentMessages.OpReport>>> sinkCaptor =
        ArgumentCaptor.forClass(Consumer.class);
    verify(executor).resultsSink(sinkCaptor.capture());
    List<AgentMessages.OpReport> reports =
        List.of(new AgentMessages.OpReport("op-2", "completed", "FAILED", null));

    sinkCaptor.getValue().accept(reports);

    verify(client).notify("agent.results", reports);
  }

  @Test
  void resultsSinkSplitsOversizedBatchIntoSizeCheckedChunks() {
    when(client.maxMessageBytes()).thenReturn(260);
    when(client.notifySize(eq("agent.results"), any()))
        .thenAnswer(
            invocation -> {
              int size = ((List<?>) invocation.getArgument(1)).size();
              return size == 0 ? 50L : 50L + size * 100L + (size - 1);
            });
    @SuppressWarnings("unchecked")
    ArgumentCaptor<Consumer<List<AgentMessages.OpReport>>> sinkCaptor =
        ArgumentCaptor.forClass(Consumer.class);
    verify(executor).resultsSink(sinkCaptor.capture());
    List<AgentMessages.OpReport> reports =
        List.of(
            new AgentMessages.OpReport("op-1", "completed", "SUCCEEDED", "{}"),
            new AgentMessages.OpReport("op-2", "completed", "SUCCEEDED", "{}"),
            new AgentMessages.OpReport("op-3", "completed", "SUCCEEDED", "{}"),
            new AgentMessages.OpReport("op-4", "completed", "SUCCEEDED", "{}"),
            new AgentMessages.OpReport("op-5", "completed", "SUCCEEDED", "{}"));

    sinkCaptor.getValue().accept(reports);

    @SuppressWarnings("unchecked")
    ArgumentCaptor<List<AgentMessages.OpReport>> sent = ArgumentCaptor.forClass(List.class);
    verify(client, times(3)).notify(eq("agent.results"), sent.capture());
    assertThat(sent.getAllValues()).extracting(List::size).containsExactly(2, 2, 1);
    assertThat(sent.getAllValues().stream().flatMap(List::stream).toList())
        .containsExactlyElementsOf(reports);
  }

  @Test
  void channelHealthFlipsOnConnectAndDestroy() throws Exception {
    assertThat(runner.channelHealth().connected())
        .as("从未连接：connected=false（健康指示器 DOWN 的数据源）")
        .isFalse();
    assertThat(runner.channelHealth().registered()).isFalse();

    runner.onConnected();

    assertThat(runner.channelHealth().connected()).isTrue();
    assertThat(runner.channelHealth().registered()).isTrue();
    assertThat(runner.channelHealth().connectionsEstablished()).isEqualTo(1);

    runner.onConnected();
    assertThat(runner.channelHealth().connectionsEstablished()).isEqualTo(2);

    runner.run(null);
    runner.destroy();
    assertThat(runner.channelHealth().connected()).as("停机后复位 DOWN").isFalse();
    assertThat(runner.channelHealth().registered()).isFalse();
  }

  @Test
  void heartbeatOnceReportsProbeOutcomePerInstance() {
    driver.nextHealth = InstanceHealth.up("ok", java.util.Set.of("ctx-1"));

    runner.heartbeatOnce();

    AgentMessages.HeartbeatRequest sent = heartbeatPayload();
    assertThat(sent.instances().get(0).healthy()).isTrue();
    assertThat(sent.instances().get(0).discoveredContexts()).containsExactly("ctx-1");

    assertThat(sent.instances().get(0).detail()).isEqualTo("ok");
  }

  @Test
  void heartbeatOnceForwardsGaugesFromProbe() {
    driver.nextHealth = InstanceHealth.up("ok", java.util.Map.of("connections", 26L));

    runner.heartbeatOnce();

    assertThat(heartbeatPayload().instances().get(0).gauges()).containsEntry("connections", 26L);
  }

  @Test
  void heartbeatOnceReportsDownWhenProbeSaysDown() {
    driver.nextHealth = InstanceHealth.down("SELECT 1 failed: Connection refused");

    runner.heartbeatOnce();

    AgentMessages.HeartbeatRequest.AgentInstanceHealth report =
        heartbeatPayload().instances().get(0);
    assertThat(report.healthy()).isFalse();
    assertThat(report.discoveredContexts()).isNull();

    assertThat(report.detail()).isEqualTo("SELECT 1 failed: Connection refused");
  }

  @Test
  void heartbeatOnceReportsDownWhenProbeThrows() {
    driver.probeFailure = new IllegalStateException("probe boom");

    assertThatCode(() -> runner.heartbeatOnce()).doesNotThrowAnyException();

    AgentMessages.HeartbeatRequest.AgentInstanceHealth report =
        heartbeatPayload().instances().get(0);
    assertThat(report.healthy()).isFalse();

    assertThat(report.detail()).isNull();
  }

  @Test
  void heartbeatOnceReportsDownWhenDriverMissing() {
    properties.setInstances(List.of(instance("inst-2", "nosuchcat")));

    runner.heartbeatOnce();

    AgentMessages.HeartbeatRequest.AgentInstanceHealth report =
        heartbeatPayload().instances().get(0);
    assertThat(report.name()).isEqualTo("inst-2");
    assertThat(report.healthy()).isFalse();

    assertThat(report.detail()).isNull();
  }

  @Test
  void heartbeatScheduledAtConfiguredInterval() throws Exception {
    properties.setHeartbeatInterval(Duration.ofMillis(80));
    runner = newRunner();
    runner.run(null);

    awaitHeartbeatTick();

    runner.destroy();
  }

  @Test
  void ensureConnectionRetriesConnectWithCurrentCredentials() {
    tokenClient.currentToken = "tok-2";

    runner.ensureConnection();

    verify(client).connect(EXPECTED_WS_URI, "Bearer tok-2");
  }

  @Test
  void ensureConnectionDegradesWhenTokenUnavailable() {
    tokenClient.failure =
        new ServiceUnavailableException(KailashErrorCode.SERVICE_UNAVAILABLE, "login down");

    assertThatCode(() -> runner.ensureConnection())
        .as("保活轮 login 失败降级 warn（不抛——调度任务异常会终止周期），下轮重试")
        .doesNotThrowAnyException();
  }

  @Test
  void wsUriDerivation() throws Exception {
    assertWsUri("http://kailash:18080", "ws://kailash:18080/api/internal/dataplane/agent-ws");
    assertWsUri(
        "https://saas.example.com/", "wss://saas.example.com/api/internal/dataplane/agent-ws");

    properties.setControlPlaneUrl("kailash:18080");
    assertThatThrownBy(this::newRunner)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("agent.control-plane-url");
  }

  @Test
  void destroyWithoutRunIsSafe() {
    assertThatCode(() -> runner.destroy()).doesNotThrowAnyException();
  }

  private static Instance instance(String name, String category) {
    Instance instance = new Instance();
    instance.setName(name);
    instance.setCategory(category);
    instance.setEndpoint(name + ":5432");
    instance.setCapacity(5);
    return instance;
  }

  private AgentConnectionRunner newRunner() {
    return new AgentConnectionRunner(
        properties,
        new LocalAgentInstanceCatalog(properties),
        new AgentDriverRegistry(List.of(driver)),
        executor,
        tokenClient,
        client);
  }

  private void assertWsUri(String controlPlaneUrl, String expectedWsUri) throws Exception {
    properties.setControlPlaneUrl(controlPlaneUrl);
    tokenClient = new FakeTokenClient("tok-1");
    JsonRpcClient freshClient = mock(JsonRpcClient.class);
    AgentConnectionRunner derived =
        new AgentConnectionRunner(
            properties,
            new LocalAgentInstanceCatalog(properties),
            new AgentDriverRegistry(List.of(driver)),
            executor,
            tokenClient,
            freshClient);
    derived.run(null);
    verify(freshClient).connect(URI.create(expectedWsUri), "Bearer tok-1");
    derived.destroy();
  }

  private AgentMessages.HeartbeatRequest heartbeatPayload() {
    ArgumentCaptor<Object> params = ArgumentCaptor.forClass(Object.class);
    verify(client).notify(eq("agent.heartbeat"), params.capture());
    return (AgentMessages.HeartbeatRequest) params.getValue();
  }

  private void awaitHeartbeatTick() throws InterruptedException {
    long deadline = System.currentTimeMillis() + 5_000;
    while (System.currentTimeMillis() < deadline) {
      try {
        verify(client, atLeastOnce()).notify(eq("agent.heartbeat"), any());
        return;
      } catch (AssertionError notYet) {
        Thread.sleep(20);
      }
    }

    verify(client, atLeastOnce()).notify(eq("agent.heartbeat"), any());
  }

  static class FakeTokenClient extends AgentTokenClient {

    String currentToken;
    RuntimeException failure;

    FakeTokenClient(String initialToken) {
      super("http://localhost:1", "agent-1", "pw", Duration.ofSeconds(1));
      this.currentToken = initialToken;
    }

    @Override
    public String authorizationHeader() {
      if (failure != null) {
        throw failure;
      }
      return "Bearer " + currentToken;
    }
  }

  static class ProbeDriver implements SlotDriver {

    InstanceHealth nextHealth = InstanceHealth.up("ok");
    RuntimeException probeFailure;
    RuntimeException declarationFailure;

    final List<String> preparedInstances = new java.util.ArrayList<>();

    RuntimeException preparationFailure;
    List<String> versions = List.of();

    @Override
    public void validateInstanceDeclaration(InstanceHandle instance) {
      if (declarationFailure != null) {
        throw declarationFailure;
      }
    }

    @Override
    public void prepareInstance(InstanceHandle instance) {
      preparedInstances.add(instance.name());
      if (preparationFailure != null) {
        throw preparationFailure;
      }
    }

    @Override
    public String categoryId() {
      return "testcat";
    }

    @Override
    public List<String> supportedVersions() {
      return versions;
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
      if (probeFailure != null) {
        throw probeFailure;
      }
      return nextHealth;
    }

    @Override
    public AcquireResult acquire(ShellRequest req) {
      throw new UnsupportedOperationException("not exercised by runner tests");
    }

    @Override
    public AcquireResult acquireWithSnapshot(
        ShellRequest req, SeedPayload payload, String snapshotRef) {
      throw new UnsupportedOperationException("not exercised by runner tests");
    }

    @Override
    public void provision(SeedRequest req, SeedPayload payload) {
      throw new UnsupportedOperationException("not exercised by runner tests");
    }

    @Override
    public void deprovision(ShellRequest req) {
      throw new UnsupportedOperationException("not exercised by runner tests");
    }

    @Override
    public String snapshot(ShellRequest req) {
      throw new UnsupportedOperationException("not exercised by runner tests");
    }

    @Override
    public void restoreSameNamespace(ShellRequest req, String snapshotRef) {
      throw new UnsupportedOperationException("not exercised by runner tests");
    }

    @Override
    public void restoreSameNamespace(SeedRequest req, String snapshotRef) {
      throw new UnsupportedOperationException("not exercised by runner tests");
    }

    @Override
    public void restoreCrossNamespace(ShellRequest req, String snapshotRef) {
      throw new UnsupportedOperationException("not exercised by runner tests");
    }

    @Override
    public void restoreCrossNamespace(SeedRequest req, String snapshotRef) {
      throw new UnsupportedOperationException("not exercised by runner tests");
    }

    @Override
    public ProbeResult.HealthProbe probeHealth(Slot slot) {
      throw new UnsupportedOperationException("not exercised by runner tests");
    }

    @Override
    public ProbeResult.LogsProbe probeLogs(ShellRequest req, int page, int size, String query) {
      throw new UnsupportedOperationException("not exercised by runner tests");
    }

    @Override
    public ProbeResult.StatsProbe probeStats(Slot slot) {
      throw new UnsupportedOperationException("not exercised by runner tests");
    }
  }
}
