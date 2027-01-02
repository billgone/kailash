/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.hatchet;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.plugin.hatchet.driver.HatchetAdminClient;
import com.wxcount.kailash.plugin.hatchet.driver.HatchetAdminSession;
import com.wxcount.kailash.plugin.hatchet.driver.HatchetInstanceClients;
import com.wxcount.kailash.plugin.hatchet.driver.HatchetManagementException;
import com.wxcount.kailash.plugin.hatchet.driver.HatchetPluginProperties;
import com.wxcount.kailash.plugin.hatchet.driver.HatchetSchedulerPartitionAssigner;
import com.wxcount.kailash.plugin.hatchet.driver.HatchetSlotDriver;
import com.wxcount.kailash.plugin.hatchet.driver.HatchetSnapshotSupport;
import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.InstanceHealth;
import com.wxcount.kailash.sdk.dto.ProbeResult;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import javax.sql.DataSource;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.core5.http.ClassicHttpRequest;
import org.apache.hc.core5.http.io.HttpClientResponseHandler;
import org.apache.hc.core5.http.message.BasicClassicHttpResponse;
import org.apache.hc.core5.http.message.BasicHeader;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class HatchetSlotDriverProbeTest {

  private static final String INSTANCE_NAME = "ut-hatchet";
  private static final String TENANT_ID = "uuid-1";
  private static final ObjectMapper MAPPER = new ObjectMapper();

  private static final InstanceHandle HANDLE =
      new InstanceHandle(
          INSTANCE_NAME,
          "hatchet",
          null,
          "hatchet:7077",
          "http://hatchet:8888",
          new SlotCredentials("admin@example.com", "secret", null),
          Map.of());

  private HatchetAdminClient admin;
  private HatchetAdminSession session;
  private HatchetSlotDriver driver;
  private HatchetSnapshotSupport snapshotSupport;
  private ListAppender<ILoggingEvent> logEvents;
  private Logger driverLogger;

  @BeforeEach
  void setUp() {
    admin = mock(HatchetAdminClient.class);

    session = mock(HatchetAdminSession.class);
    when(admin.openSession()).thenReturn(session);
    InstanceCatalog catalog = mock(InstanceCatalog.class);
    when(catalog.require("hatchet", INSTANCE_NAME)).thenReturn(HANDLE);
    HatchetInstanceClients clients = new HatchetInstanceClients(h -> admin, h -> admin);

    snapshotSupport = new HatchetSnapshotSupport(new InMemorySnapshotStore(), clients);
    driver =
        new HatchetSlotDriver(
            catalog,
            new HatchetPluginProperties(),
            clients,
            snapshotSupport,
            new HatchetSchedulerPartitionAssigner(h -> mock(DataSource.class)));
    driverLogger = (Logger) LoggerFactory.getLogger(HatchetSlotDriver.class);
    logEvents = new ListAppender<>();
    logEvents.start();
    driverLogger.addAppender(logEvents);
  }

  @AfterEach
  void tearDown() {
    driverLogger.detachAppender(logEvents);

    snapshotSupport.close();
  }

  private static Slot slotOf(String slotId) {
    return new Slot(
        slotId,
        "hatchet",
        TENANT_ID,
        null,
        null,
        null,
        SlotStatus.PROVISIONED,
        null,
        null,
        null,
        null,
        new InstanceDescriptor(INSTANCE_NAME, "hatchet", null, null, null, true, 0, 1, null));
  }

  private static ShellRequest shell(Slot slot) {
    return new ShellRequest(
        slot.slotId(),
        slot.resourceName(),
        null,
        new ShellSpec(null, null, null, null, null, null),
        HANDLE);
  }

  @Test
  void probeHealth_tenantPresent_UP() {
    when(session.findTenant(TENANT_ID))
        .thenReturn(
            Optional.of(new HatchetAdminClient.TenantInfo(TENANT_ID, "kailash-slot-s1", "n")));
    Slot slot = slotOf("s1");

    ProbeResult.HealthProbe probe = driver.probeHealth(slot);

    assertThat(probe.slotId()).isEqualTo("s1");
    assertThat(probe.status()).isEqualTo(SlotStatus.PROVISIONED);
    assertThat(probe.healthDetail()).isEqualTo("UP");
    assertThat(probe.probedAt()).isNotNull();
  }

  @Test
  void probeHealth_tenant404_DOWN() {

    when(session.findTenant(TENANT_ID)).thenReturn(Optional.empty());
    Slot slot = slotOf("s1");

    ProbeResult.HealthProbe probe = driver.probeHealth(slot);

    assertThat(probe.healthDetail()).isEqualTo("DOWN");
  }

  @Test
  void probeHealth_managementPlaneError_DOWNWithErrorLogAndStacktrace() {
    HatchetManagementException boom =
        new HatchetManagementException("management plane connection failed", 500);
    when(session.findTenant(TENANT_ID)).thenThrow(boom);
    Slot slot = slotOf("s1");

    ProbeResult.HealthProbe probe = driver.probeHealth(slot);

    assertThat(probe.healthDetail()).isEqualTo("DOWN");

    List<ILoggingEvent> errors =
        logEvents.list.stream()
            .filter(e -> e.getLevel() == Level.ERROR)
            .filter(e -> e.getFormattedMessage().contains("probeHealth failed"))
            .toList();
    assertThat(errors).hasSize(1);
    assertThat(errors.get(0).getFormattedMessage()).contains("s1").contains(TENANT_ID);
    assertThat(errors.get(0).getThrowableProxy()).isNotNull();
    assertThat(errors.get(0).getThrowableProxy().getClassName())
        .isEqualTo(HatchetManagementException.class.getName());
  }

  @Test
  void probeHealth_instanceNotRegistered_propagatesBadRequest() {

    InstanceCatalog catalog = mock(InstanceCatalog.class);
    when(catalog.require("hatchet", INSTANCE_NAME))
        .thenThrow(
            new BadRequestException(
                KailashErrorCode.INVALID_ARGUMENT,
                "instance hatchet/"
                    + INSTANCE_NAME
                    + " is not declared in this agent's"
                    + " configuration"));
    HatchetInstanceClients clients = new HatchetInstanceClients(h -> admin, h -> admin);

    try (HatchetSnapshotSupport snapshotSupport =
        new HatchetSnapshotSupport(new InMemorySnapshotStore(), clients)) {
      HatchetSlotDriver isolated =
          new HatchetSlotDriver(
              catalog,
              new HatchetPluginProperties(),
              clients,
              snapshotSupport,
              new HatchetSchedulerPartitionAssigner(h -> mock(DataSource.class)));
      Slot slot = slotOf("s1");

      assertThatThrownBy(() -> isolated.probeHealth(slot))
          .isInstanceOf(BadRequestException.class)
          .hasMessageContaining("not declared");

      verifyNoInteractions(admin);
    }
  }

  @Test
  void probeStats_instanceNotRegistered_propagatesBadRequest() {
    InstanceCatalog catalog = mock(InstanceCatalog.class);
    when(catalog.require("hatchet", INSTANCE_NAME))
        .thenThrow(
            new BadRequestException(
                KailashErrorCode.INVALID_ARGUMENT,
                "instance hatchet/"
                    + INSTANCE_NAME
                    + " is not declared in this agent's"
                    + " configuration"));
    HatchetInstanceClients clients = new HatchetInstanceClients(h -> admin, h -> admin);
    try (HatchetSnapshotSupport snapshotSupport =
        new HatchetSnapshotSupport(new InMemorySnapshotStore(), clients)) {
      HatchetSlotDriver isolated =
          new HatchetSlotDriver(
              catalog,
              new HatchetPluginProperties(),
              clients,
              snapshotSupport,
              new HatchetSchedulerPartitionAssigner(h -> mock(DataSource.class)));
      Slot slot = slotOf("s1");

      assertThatThrownBy(() -> isolated.probeStats(slot))
          .isInstanceOf(BadRequestException.class)
          .hasMessageContaining("not declared");
      verifyNoInteractions(admin);
    }
  }

  @Test
  void probeStats_aggregatesQueueAndTaskStats() {

    when(session.queueMetrics(TENANT_ID))
        .thenReturn(
            MAPPER.readTree(
                "{\"queues\":{\"default\":{\"numQueued\":3,\"numRunning\":2,\"numPending\":1}}}"));
    when(session.taskStats(TENANT_ID))
        .thenReturn(
            MAPPER.readTree("{\"my-task\":{\"queued\":{\"total\":3},\"running\":{\"total\":2}}}"));
    Slot slot = slotOf("s1");

    ProbeResult.StatsProbe probe = driver.probeStats(slot);

    assertThat(probe.slotId()).isEqualTo("s1");

    assertThat(probe.docCount()).isEqualTo(6L);

    assertThat(probe.extra()).containsKey("queueMetrics").containsKey("taskStats");
    @SuppressWarnings("unchecked")
    Map<String, Object> queueMetrics = (Map<String, Object>) probe.extra().get("queueMetrics");
    assertThat(queueMetrics).containsKey("queues");
    @SuppressWarnings("unchecked")
    Map<String, Object> taskStats = (Map<String, Object>) probe.extra().get("taskStats");
    assertThat(taskStats).containsKey("my-task");
  }

  @Test
  void probeLogs_emptyPageZeroManagementPlaneCalls() {
    Slot slot = slotOf("s1");

    ProbeResult.LogsProbe probe = driver.probeLogs(shell(slot), 2, 50, "anything");

    assertThat(probe.slotId()).isEqualTo("s1");
    assertThat(probe.page()).isEqualTo(2);
    assertThat(probe.size()).isEqualTo(50);
    assertThat(probe.total()).isZero();
    assertThat(probe.entries()).isEmpty();
    verifyNoInteractions(admin);
  }

  @Test
  @SuppressWarnings("unchecked")
  void probeInstanceHealth_usesProbeClientFactory_notCachedVerbClient() {
    HatchetAdminSession probeSession = mock(HatchetAdminSession.class);
    HatchetAdminClient probeClient = mock(HatchetAdminClient.class);
    when(probeClient.openSession()).thenReturn(probeSession);
    Function<InstanceHandle, HatchetAdminClient> verbFactory = mock(Function.class);
    Function<InstanceHandle, HatchetAdminClient> probeFactory = mock(Function.class);
    when(probeFactory.apply(any())).thenReturn(probeClient);

    HatchetInstanceClients clients = new HatchetInstanceClients(verbFactory, probeFactory);

    try (HatchetSnapshotSupport snapshotSupport =
        new HatchetSnapshotSupport(new InMemorySnapshotStore(), clients)) {
      HatchetSlotDriver isolated =
          new HatchetSlotDriver(
              mock(InstanceCatalog.class),
              new HatchetPluginProperties(),
              clients,
              snapshotSupport,
              new HatchetSchedulerPartitionAssigner(h -> mock(DataSource.class)));

      InstanceHealth health = isolated.probeInstanceHealth(HANDLE);

      assertThat(health.up()).isTrue();

      verify(probeFactory).apply(HANDLE);

      verify(verbFactory, never()).apply( any());

    }
  }

  @Test
  void probeInstanceHealth_missingManagementUrl_propagatesBadRequest() {
    InstanceHandle broken =
        new InstanceHandle("ut-broken", "hatchet", null, "hatchet:7077", null, null, Map.of());
    HatchetInstanceClients clients = new HatchetInstanceClients();
    try (HatchetSnapshotSupport snapshotSupport =
        new HatchetSnapshotSupport(new InMemorySnapshotStore(), clients)) {
      HatchetSlotDriver productionDriver =
          new HatchetSlotDriver(
              mock(InstanceCatalog.class),
              new HatchetPluginProperties(),
              clients,
              snapshotSupport,
              new HatchetSchedulerPartitionAssigner());

      assertThatThrownBy(() -> productionDriver.probeInstanceHealth(broken))
          .isInstanceOf(BadRequestException.class)
          .hasMessageContaining("managementUrl");
    }
  }

  @Test
  void probeInstanceHealth_loginFailure_returnsDownWithWarn() {
    HatchetAdminClient probeClient = mock(HatchetAdminClient.class);
    when(probeClient.openSession())
        .thenThrow(new HatchetManagementException("management plane connection failed", 500));
    @SuppressWarnings("unchecked")
    Function<InstanceHandle, HatchetAdminClient> probeFactory = mock(Function.class);
    when(probeFactory.apply(any())).thenReturn(probeClient);
    HatchetInstanceClients clients = new HatchetInstanceClients(h -> admin, probeFactory);
    try (HatchetSnapshotSupport snapshotSupport =
        new HatchetSnapshotSupport(new InMemorySnapshotStore(), clients)) {
      HatchetSlotDriver isolated =
          new HatchetSlotDriver(
              mock(InstanceCatalog.class),
              new HatchetPluginProperties(),
              clients,
              snapshotSupport,
              new HatchetSchedulerPartitionAssigner(h -> mock(DataSource.class)));

      InstanceHealth health = isolated.probeInstanceHealth(HANDLE);

      assertThat(health.up()).isFalse();
      assertThat(health.detail())
          .contains("management plane login failed")
          .contains("management plane connection failed");

      List<ILoggingEvent> warns =
          logEvents.list.stream().filter(e -> e.getLevel() == Level.WARN).toList();
      assertThat(warns).hasSize(1);
      assertThat(warns.get(0).getFormattedMessage())
          .contains("instance probe failed")
          .contains(INSTANCE_NAME);
      assertThat(warns.get(0).getThrowableProxy()).isNotNull();
    }
  }

  @Test
  void probeInstanceHealth_logoutFailure_staysUp() throws Exception {
    CloseableHttpClient http = mock(CloseableHttpClient.class);

    when(http.execute(any(ClassicHttpRequest.class), any(HttpClientResponseHandler.class)))
        .thenAnswer(
            inv -> {
              ClassicHttpRequest req = inv.getArgument(0);
              HttpClientResponseHandler<Object> handler = inv.getArgument(1);
              if (req.getPath().equals("/api/v1/users/login")) {
                BasicClassicHttpResponse login = new BasicClassicHttpResponse(200);
                login.addHeader(
                    new BasicHeader("Set-Cookie", "hatchet=probe.jwt; Path=/; HttpOnly"));
                return handler.handleResponse(login);
              }
              assertThat(req.getPath()).isEqualTo("/api/v1/users/logout");
              throw new IOException("connection reset by peer");
            });
    try (HatchetAdminClient probeClient =
        new HatchetAdminClient(HANDLE.managementUrl(), HANDLE.adminCredentials(), http)) {
      HatchetInstanceClients clients = new HatchetInstanceClients(h -> admin, h -> probeClient);
      try (HatchetSnapshotSupport snapshotSupport =
          new HatchetSnapshotSupport(new InMemorySnapshotStore(), clients)) {
        HatchetSlotDriver isolated =
            new HatchetSlotDriver(
                mock(InstanceCatalog.class),
                new HatchetPluginProperties(),
                clients,
                snapshotSupport,
                new HatchetSchedulerPartitionAssigner(h -> mock(DataSource.class)));

        InstanceHealth health = isolated.probeInstanceHealth(HANDLE);

        assertThat(health.up()).isTrue();

        verify(http, times(1))
            .execute(
                argThat(
                    (ClassicHttpRequest r) ->
                        "POST".equals(r.getMethod()) && r.getPath().equals("/api/v1/users/logout")),
                any(HttpClientResponseHandler.class));

        assertThat(logEvents.list).isEmpty();
      }
    }
  }
}
