/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.demo.driver;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.plugin.demo.DemoConnection;
import com.wxcount.kailash.plugin.demo.DemoSeedPayload;
import com.wxcount.kailash.plugin.demo.DemoSlotSpec;
import com.wxcount.kailash.plugin.demo.DemoSpecTranslator;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.InstanceHealth;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DemoSlotDriverTest {
  static {
    ((ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(DemoSlotDriver.class))
        .setLevel(ch.qos.logback.classic.Level.DEBUG);
  }

  private static final String INSTANCE_NAME = "ut-demo-instance";

  private ListAppender<ILoggingEvent> logEvents;

  private Logger driverLogger;

  @BeforeEach
  void setUpLogCapture() {
    driverLogger = (Logger) LoggerFactory.getLogger(DemoSlotDriver.class);
    logEvents = new ListAppender<>();
    logEvents.start();
    driverLogger.addAppender(logEvents);
  }

  @AfterEach
  void tearDownLogCapture() {
    driverLogger.detachAppender(logEvents);
  }

  private static Slot slot(String slotId) {
    return new Slot(
        slotId,
        "demo",
        "demo-" + slotId,
        null,
        null,
        null,
        SlotStatus.ALLOCATED,
        null,
        null,
        null,
        null,
        null);
  }

  private static ShellRequest shell(Slot slot, DemoSlotSpec spec) {
    return new ShellRequest(
        slot.slotId(), slot.resourceName(), null, DemoSpecTranslator.toShellSpec(spec), null);
  }

  @Test
  @DisplayName("acquire guard: requestedCredentials non-null → 400 INVALID_ARGUMENT")
  void acquire_rejectsRequestedCredentials() {
    DemoSlotDriver driver = new DemoSlotDriver(new DemoPluginProperties());
    DemoSlotSpec spec = new DemoSlotSpec(null, null);
    spec.setRequestedCredentials(new SlotCredentials("u1", "p1", null));

    assertThatThrownBy(() -> driver.acquire(shell(slot("slot-g1"), spec)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("requestedCredentials")
        .satisfies(
            e ->
                assertThat(((BadRequestException) e).getErrorCode())
                    .isEqualTo(SlotErrorCode.SPEC_FIELD_INVALID));
  }

  @Test
  @DisplayName("acquire guard: precreateResource non-null → 400 INVALID_ARGUMENT")
  void acquire_rejectsPrecreateResourceOverride() {
    DemoSlotDriver driver = new DemoSlotDriver(new DemoPluginProperties());
    DemoSlotSpec spec = new DemoSlotSpec(null, null);
    spec.setPrecreateResource(Boolean.TRUE);

    assertThatThrownBy(() -> driver.acquire(shell(slot("slot-g2"), spec)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("precreateResource")
        .satisfies(
            e ->
                assertThat(((BadRequestException) e).getErrorCode())
                    .isEqualTo(SlotErrorCode.SPEC_FIELD_INVALID));
  }

  @Test
  @DisplayName("provision guard: payload not DemoSeedPayload → PROVISION_FAILED")
  void provision_rejectsForeignPayloadType() {
    DemoSlotDriver driver = new DemoSlotDriver(new DemoPluginProperties());
    SeedRequest req = new SeedRequest("slot-p1", "demo-slot-p1", null, new DemoConnection(), null);

    assertThatThrownBy(() -> driver.provision(req, new SeedPayload() {}))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("SeedPayload must be DemoSeedPayload for demo")
        .satisfies(
            e ->
                assertThat(((InternalErrorException) e).getErrorCode())
                    .isEqualTo(SlotErrorCode.PROVISION_FAILED));
  }

  @Test
  @DisplayName("restore guard: unknown snapshotRef → 400 INVALID_ARGUMENT")
  void restore_rejectsUnknownSnapshotRef() {
    DemoSlotDriver driver = new DemoSlotDriver(new DemoPluginProperties());
    DemoSlotSpec spec = new DemoSlotSpec(null, null);
    ShellRequest req = shell(slot("slot-r1"), spec);

    assertThatThrownBy(() -> driver.restoreSameNamespace(req, "demo-snapshot-nonexistent"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("snapshot does not exist")
        .satisfies(
            e ->
                assertThat(((BadRequestException) e).getErrorCode())
                    .isEqualTo(SystemErrorCode.INVALID_ARGUMENT));
  }

  private static InstanceHandle handle(String endpoint) {
    return new InstanceHandle(INSTANCE_NAME, "demo", null, endpoint, null, null, Map.of());
  }

  @Test
  @DisplayName("probe: tcp port reachable → up, no warn")
  void probeInstanceHealth_tcpReachable_returnsUpWithoutWarn() throws IOException {
    DemoSlotDriver driver = new DemoSlotDriver(new DemoPluginProperties());
    try (ServerSocket port = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
      InstanceHealth health =
          driver.probeInstanceHealth(handle("demo://127.0.0.1:" + port.getLocalPort()));

      assertThat(health.up()).isTrue();
      assertThat(logEvents.list.stream().filter(e -> e.getLevel() == Level.WARN)).isEmpty();
    }
  }

  @Test
  @DisplayName("probe: tcp port dead → down + warn")
  void probeInstanceHealth_tcpUnreachable_returnsDownWithWarn() throws IOException {
    DemoSlotDriver driver = new DemoSlotDriver(new DemoPluginProperties());
    int deadPort;
    try (ServerSocket s = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
      deadPort = s.getLocalPort();
    }

    InstanceHealth health = driver.probeInstanceHealth(handle("demo://127.0.0.1:" + deadPort));

    assertThat(health.up()).isFalse();
    assertThat(health.detail()).contains("unreachable");
    List<ILoggingEvent> warns =
        logEvents.list.stream().filter(e -> e.getLevel() == Level.WARN).toList();
    assertThat(warns).hasSize(1);
    assertThat(warns.get(0).getFormattedMessage())
        .contains("instance probe failed")
        .contains(INSTANCE_NAME)
        .contains("unreachable");
  }

  @Test
  void lifecycleFailuresAndInstancePreparationAreCovered() {
    DemoSlotDriver driver = new DemoSlotDriver(new DemoPluginProperties());
    ShellRequest request = shell(slot("slot-fail"), new DemoSlotSpec(null, null));
    @SuppressWarnings("unchecked")
    Map<String, List<String>> slotData = org.mockito.Mockito.mock(Map.class);
    org.mockito.Mockito.when(
            slotData.computeIfPresent(
                org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any()))
        .thenThrow(new IllegalStateException("slot data failed"));
    org.mockito.Mockito.when(
            slotData.getOrDefault(
                org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyList()))
        .thenThrow(new IllegalStateException("slot data failed"));
    org.springframework.test.util.ReflectionTestUtils.setField(driver, "slotData", slotData);

    assertThatThrownBy(() -> driver.deprovision(request)).isInstanceOf(RuntimeException.class);
    assertThatThrownBy(() -> driver.snapshot(request)).isInstanceOf(RuntimeException.class);
    assertThatThrownBy(() -> driver.restoreCrossNamespace(request, "missing"))
        .isInstanceOf(RuntimeException.class);

    Slot probe = org.mockito.Mockito.mock(Slot.class);
    org.mockito.Mockito.when(probe.slotId())
        .thenReturn("slot-probe")
        .thenThrow(new IllegalStateException("probe failed"))
        .thenReturn("slot-probe");
    org.mockito.Mockito.when(probe.status()).thenReturn(SlotStatus.ALLOCATED);
    assertThatThrownBy(() -> driver.probeHealth(probe)).isInstanceOf(RuntimeException.class);
    Slot stats = org.mockito.Mockito.mock(Slot.class);
    org.mockito.Mockito.when(stats.slotId())
        .thenReturn("slot-stats")
        .thenThrow(new IllegalStateException("stats failed"))
        .thenReturn("slot-stats");
    org.mockito.Mockito.when(stats.status()).thenReturn(SlotStatus.ALLOCATED);
    assertThatThrownBy(() -> driver.probeStats(stats)).isInstanceOf(RuntimeException.class);
    SeedRequest crossSeed = org.mockito.Mockito.mock(SeedRequest.class);
    org.mockito.Mockito.when(crossSeed.slotId())
        .thenReturn("slot-cross-seed")
        .thenThrow(new IllegalStateException("cross seed failed"));
    assertThatThrownBy(() -> driver.restoreCrossNamespace(crossSeed, "missing"))
        .isInstanceOf(RuntimeException.class);
    ShellRequest logs = org.mockito.Mockito.mock(ShellRequest.class);
    org.mockito.Mockito.when(logs.slotId())
        .thenReturn("slot-logs")
        .thenThrow(new IllegalStateException("logs failed"))
        .thenReturn("slot-logs");
    assertThatThrownBy(() -> driver.probeLogs(logs, 1, 10, ""))
        .isInstanceOf(RuntimeException.class);
    org.assertj.core.api.Assertions.assertThatCode(
            () -> driver.prepareInstance(handle("demo://127.0.0.1:1")))
        .doesNotThrowAnyException();
    Object reason =
        org.springframework.test.util.ReflectionTestUtils.invokeMethod(
            DemoSlotDriver.class,
            "safeFailureReason",
            new java.sql.SQLException("secret", "42601"));
    assertThat(reason).isEqualTo("42601");
    Object unsupported =
        org.springframework.test.util.ReflectionTestUtils.invokeMethod(
            DemoSlotDriver.class,
            "safeFailureReason",
            new UnsupportedOperationException("unsupported"));
    assertThat(unsupported).isEqualTo("unsupported_operation");
  }

  @Test
  @DisplayName("probe: endpoint without host:port → BadRequestException propagates")
  void probeInstanceHealth_endpointWithoutPort_propagatesBadRequest() {
    DemoSlotDriver driver = new DemoSlotDriver(new DemoPluginProperties());

    assertThatThrownBy(() -> driver.probeInstanceHealth(handle("no-port-here")))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("no host:port")
        .satisfies(
            e ->
                assertThat(((BadRequestException) e).getErrorCode())
                    .isEqualTo(SystemErrorCode.INVALID_ARGUMENT));
  }
}
