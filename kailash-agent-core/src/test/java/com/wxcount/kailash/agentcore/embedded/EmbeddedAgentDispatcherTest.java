/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agentcore.embedded;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.agentcore.kernel.AgentKernel;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.ProbeResult;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class EmbeddedAgentDispatcherTest {

  private static final String CATEGORY = "testcat";

  private static final String UOE_MESSAGE =
      "static metadata not available on dispatcher; read from instance registry";

  private AgentKernel kernel;
  private EmbeddedAgentDispatcher dispatcher;

  private com.wxcount.kailash.sdk.spi.InstanceCatalog catalog;

  @BeforeEach
  void setUp() {
    kernel = mock(AgentKernel.class);
    catalog = mock(com.wxcount.kailash.sdk.spi.InstanceCatalog.class);

    org.mockito.Mockito.when(catalog.require(any(), any()))
        .thenAnswer(inv -> handleOf(inv.getArgument(0), inv.getArgument(1)));
    dispatcher = new EmbeddedAgentDispatcher(kernel, catalog);
  }

  @Test
  void routingMinimalHandleEnrichedFromCatalogBeforeKernel() {
    ShellRequest minimal =
        new ShellRequest(
            "slot-enrich",
            "kg-enrich",
            "slot-user",
            new ShellSpec("sfx", null, null, null, null, null),
            new InstanceHandle("inst-1", CATEGORY, null, null, null, null, Map.of()),
            null,
            "tenant-enrich",
            61L);
    dispatcher.acquire(minimal);

    ArgumentCaptor<ShellRequest> captor = ArgumentCaptor.forClass(ShellRequest.class);
    verify(kernel).acquire(captor.capture());
    ShellRequest forwarded = captor.getValue();
    org.assertj.core.api.Assertions.assertThat(forwarded.instance())
        .as("内核收到的句柄 = 目录全量句柄（endpoint + admin 凭证）")
        .isEqualTo(handleOf(CATEGORY, "inst-1"));
    org.assertj.core.api.Assertions.assertThat(forwarded.slotId()).isEqualTo("slot-enrich");
    org.assertj.core.api.Assertions.assertThat(forwarded.resourceName()).isEqualTo("kg-enrich");
    org.assertj.core.api.Assertions.assertThat(forwarded.slotUsername()).isEqualTo("slot-user");
    org.assertj.core.api.Assertions.assertThat(forwarded.spec()).isEqualTo(minimal.spec());
    org.assertj.core.api.Assertions.assertThat(forwarded.tenantId()).isEqualTo("tenant-enrich");
    org.assertj.core.api.Assertions.assertThat(forwarded.credentialGroupId()).isEqualTo(61L);
  }

  @Test
  void pooledLifecycleActionsRejectGenericDeprovisionAndDelegatePoolVariant() {
    ShellRequest request =
        new ShellRequest(
            "pool-1",
            "kp_old",
            "kp_role",
            null,
            null,
            null,
            null,
            null,
            com.wxcount.kailash.sdk.dto.PoolAction.RECYCLE,
            "pool-1",
            1L,
            2L,
            "kp_next",
            "kp_next_role",
            "secret",
            null,
            null,
            null,
            null,
            null,
            true);
    assertThatThrownBy(() -> dispatcher.deprovision(request))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("must use deprovisionPool");

    dispatcher.deprovisionPool(request);
    verify(kernel).deprovisionPool(request);
  }

  @Test
  void instancelessShellAndSeedRequestsPassThroughWithoutCatalogLookup() {
    ShellRequest shell = new ShellRequest("slot-null", "res", "user", null, null);
    SeedRequest seed = new SeedRequest("slot-null", "res", null, null, null, null);

    dispatcher.deprovision(shell);
    dispatcher.provision(seed, new TestSeedPayload());

    verify(kernel).deprovision(shell);
    verify(kernel).provision(seed, new TestSeedPayload());
    verifyNoInteractions(catalog);
  }

  @Test
  void acquireDelegatesToKernel() {
    ShellRequest req = shellRequest("slot-1");
    AcquireResult result = acquireResult();
    when(kernel.acquire(req)).thenReturn(result);

    AcquireResult out = dispatcher.acquire(req);

    ArgumentCaptor<ShellRequest> captor = ArgumentCaptor.forClass(ShellRequest.class);
    verify(kernel).acquire(captor.capture());
    assertThat(captor.getValue()).isEqualTo(req);
    assertThat(out).isSameAs(result);
  }

  @Test
  void acquireWithSnapshotDelegates() {
    ShellRequest req = shellRequest("slot-2");
    SeedPayload payload = new TestSeedPayload();
    AcquireResult result = acquireResult();
    when(kernel.acquireWithSnapshot(req, payload, "ref-2")).thenReturn(result);

    AcquireResult out = dispatcher.acquireWithSnapshot(req, payload, "ref-2");

    ArgumentCaptor<ShellRequest> reqCaptor = ArgumentCaptor.forClass(ShellRequest.class);
    ArgumentCaptor<SeedPayload> payloadCaptor = ArgumentCaptor.forClass(SeedPayload.class);
    ArgumentCaptor<String> refCaptor = ArgumentCaptor.forClass(String.class);
    verify(kernel)
        .acquireWithSnapshot(reqCaptor.capture(), payloadCaptor.capture(), refCaptor.capture());
    assertThat(reqCaptor.getValue()).isEqualTo(req);
    assertThat(payloadCaptor.getValue()).isSameAs(payload);
    assertThat(refCaptor.getValue()).isEqualTo("ref-2");
    assertThat(out).isSameAs(result);
  }

  @Test
  void provisionDelegates() {
    SeedRequest req = seedRequest("slot-3");
    SeedPayload payload = new TestSeedPayload();

    dispatcher.provision(req, payload);

    ArgumentCaptor<SeedRequest> reqCaptor = ArgumentCaptor.forClass(SeedRequest.class);
    ArgumentCaptor<SeedPayload> payloadCaptor = ArgumentCaptor.forClass(SeedPayload.class);
    verify(kernel).provision(reqCaptor.capture(), payloadCaptor.capture());
    assertThat(reqCaptor.getValue()).isEqualTo(req);
    assertThat(payloadCaptor.getValue()).isSameAs(payload);
  }

  @Test
  void deprovisionDelegates() {
    ShellRequest req = shellRequest("slot-4");

    dispatcher.deprovision(req);

    ArgumentCaptor<ShellRequest> captor = ArgumentCaptor.forClass(ShellRequest.class);
    verify(kernel).deprovision(captor.capture());
    assertThat(captor.getValue()).isEqualTo(req);
  }

  @Test
  void snapshotDelegates() {
    ShellRequest req = shellRequest("slot-5");
    when(kernel.snapshot(req)).thenReturn("snap-ref-5");

    String out = dispatcher.snapshot(req);

    ArgumentCaptor<ShellRequest> captor = ArgumentCaptor.forClass(ShellRequest.class);
    verify(kernel).snapshot(captor.capture());
    assertThat(captor.getValue()).isEqualTo(req);
    assertThat(out).isEqualTo("snap-ref-5");
  }

  @Test
  void restoreTwoStepPassThrough() {
    ShellRequest shellReq = shellRequest("slot-6");
    SeedRequest seedReq = seedRequest("slot-6");

    dispatcher.restoreSameNamespace(shellReq, "ref-6");
    dispatcher.restoreSameNamespace(seedReq, "ref-6");

    ArgumentCaptor<ShellRequest> shellCaptor = ArgumentCaptor.forClass(ShellRequest.class);
    ArgumentCaptor<String> shellRefCaptor = ArgumentCaptor.forClass(String.class);
    verify(kernel).restoreSameNamespace(shellCaptor.capture(), shellRefCaptor.capture());
    assertThat(shellCaptor.getValue()).isEqualTo(shellReq);
    assertThat(shellRefCaptor.getValue()).isEqualTo("ref-6");

    ArgumentCaptor<SeedRequest> seedCaptor = ArgumentCaptor.forClass(SeedRequest.class);
    ArgumentCaptor<String> seedRefCaptor = ArgumentCaptor.forClass(String.class);
    verify(kernel).restoreSameNamespace(seedCaptor.capture(), seedRefCaptor.capture());
    assertThat(seedCaptor.getValue()).isEqualTo(seedReq);
    assertThat(seedRefCaptor.getValue()).isEqualTo("ref-6");
  }

  @Test
  void probeMethodsPassThrough() {
    Slot slot = slotOf("slot-7");
    ShellRequest req = shellRequest("slot-7");
    ProbeResult.HealthProbe health =
        new ProbeResult.HealthProbe("slot-7", SlotStatus.PROVISIONED, "green", null);
    ProbeResult.LogsProbe logs = new ProbeResult.LogsProbe("slot-7", 2, 50, 0, List.of());
    ProbeResult.StatsProbe stats = new ProbeResult.StatsProbe("slot-7", 9, "1.2mb", Map.of());
    when(kernel.probeHealth(slot)).thenReturn(health);
    when(kernel.probeLogs(req, 2, 50, "err")).thenReturn(logs);
    when(kernel.probeStats(slot)).thenReturn(stats);

    ProbeResult.HealthProbe healthOut = dispatcher.probeHealth(slot);
    ProbeResult.LogsProbe logsOut = dispatcher.probeLogs(req, 2, 50, "err");
    ProbeResult.StatsProbe statsOut = dispatcher.probeStats(slot);

    ArgumentCaptor<Slot> healthSlotCaptor = ArgumentCaptor.forClass(Slot.class);
    verify(kernel).probeHealth(healthSlotCaptor.capture());
    assertThat(healthSlotCaptor.getValue()).isSameAs(slot);
    assertThat(healthOut).isSameAs(health);

    ArgumentCaptor<ShellRequest> logsReqCaptor = ArgumentCaptor.forClass(ShellRequest.class);
    ArgumentCaptor<Integer> pageCaptor = ArgumentCaptor.forClass(Integer.class);
    ArgumentCaptor<Integer> sizeCaptor = ArgumentCaptor.forClass(Integer.class);
    ArgumentCaptor<String> queryCaptor = ArgumentCaptor.forClass(String.class);
    verify(kernel)
        .probeLogs(
            logsReqCaptor.capture(),
            pageCaptor.capture(),
            sizeCaptor.capture(),
            queryCaptor.capture());
    assertThat(logsReqCaptor.getValue()).isEqualTo(req);
    assertThat(pageCaptor.getValue()).isEqualTo(2);
    assertThat(sizeCaptor.getValue()).isEqualTo(50);
    assertThat(queryCaptor.getValue()).isEqualTo("err");
    assertThat(logsOut).isSameAs(logs);

    ArgumentCaptor<Slot> statsSlotCaptor = ArgumentCaptor.forClass(Slot.class);
    verify(kernel).probeStats(statsSlotCaptor.capture());
    assertThat(statsSlotCaptor.getValue()).isSameAs(slot);
    assertThat(statsOut).isSameAs(stats);
  }

  @Test
  void staticMetadataThrowsUoe() {
    assertUoe(() -> dispatcher.categoryId());
    assertUoe(() -> dispatcher.supportedVersions());
    assertUoe(() -> dispatcher.requiresInstances());
    assertUoe(() -> dispatcher.requiresAdminCredentials());
    assertUoe(() -> dispatcher.maxCapacity());
    assertUoe(() -> dispatcher.pickResourceSlot(List.of("kg-x")));
    assertUoe(() -> dispatcher.probeInstanceHealth(handleOf(CATEGORY, "inst-1")));
    assertUoe(() -> dispatcher.prepareInstance(handleOf(CATEGORY, "inst-1")));
    assertUoe(() -> dispatcher.restoreCrossNamespace(shellRequest("slot-8"), "ref-8"));
    assertUoe(() -> dispatcher.restoreCrossNamespace(seedRequest("slot-8"), "ref-8"));

    verifyNoInteractions(kernel);
  }

  @Test
  void kernelExceptionPropagatesUnwrapped() {
    ShellRequest req = shellRequest("slot-9");
    BadRequestException boom =
        new BadRequestException(KailashErrorCode.INVALID_ARGUMENT, "kernel boom");
    when(kernel.acquire(any(ShellRequest.class))).thenThrow(boom);
    assertThatThrownBy(() -> dispatcher.acquire(req)).isSameAs(boom);

    BadRequestException voidBoom =
        new BadRequestException(KailashErrorCode.INVALID_ARGUMENT, "kernel void boom");
    doThrow(voidBoom).when(kernel).deprovision(req);
    assertThatThrownBy(() -> dispatcher.deprovision(req)).isSameAs(voidBoom);
  }

  private void assertUoe(Runnable call) {
    assertThatThrownBy(call::run)
        .isInstanceOf(InternalErrorException.class)
        .hasMessage(UOE_MESSAGE);
  }

  private static AcquireResult acquireResult() {
    return new AcquireResult(new SlotCredentials("slot-user", "slot-pass", null), "kg-final");
  }

  private static InstanceHandle handleOf(String category, String name) {
    return new InstanceHandle(
        name,
        category,
        null,
        name + ":5432",
        null,
        new SlotCredentials("admin", "adminpw", null),
        Map.of());
  }

  private static ShellRequest shellRequest(String slotId) {
    return new ShellRequest(
        slotId,
        "kg-final",
        "slot-user",
        new ShellSpec("test-suffix", null, null, null, null, null),
        handleOf(CATEGORY, "inst-1"));
  }

  private static SeedRequest seedRequest(String slotId) {
    return new SeedRequest(
        slotId,
        "kg-final",
        new SlotCredentials("slot-user", "slot-pass", null),
        null,
        handleOf(CATEGORY, "inst-1"));
  }

  private static Slot slotOf(String slotId) {
    return new Slot(
        slotId,
        CATEGORY,
        "kg-final",
        null,
        null,
        new SlotCredentials("slot-user", "slot-pass", null),
        SlotStatus.PROVISIONED,
        null,
        null,
        null,
        null,
        null);
  }

  record TestSeedPayload() implements SeedPayload {}

  @Test
  void reconcileEnrichesHandleAndDelegatesToKernel() {
    InstanceHandle minimal =
        new InstanceHandle(
            "inst-1", "postgresql", null, "stub://inst-1", null, null, java.util.Map.of());
    InstanceHandle full =
        new InstanceHandle(
            "inst-1", "postgresql", "18", "pg://real:5432", null, null, java.util.Map.of());
    org.mockito.Mockito.when(catalog.require("postgresql", "inst-1")).thenReturn(full);
    java.util.Collection<Slot> slots = java.util.List.of();
    com.wxcount.kailash.sdk.dto.ReconcileResult expected =
        new com.wxcount.kailash.sdk.dto.ReconcileResult(
            java.util.Set.of("s-1"), java.util.Set.of(), java.util.Set.of(), false);
    org.mockito.Mockito.when(kernel.reconcile(full, slots)).thenReturn(expected);

    com.wxcount.kailash.sdk.dto.ReconcileResult out = dispatcher.reconcile(minimal, slots);

    assertThat(out).isSameAs(expected);
    org.mockito.Mockito.verify(kernel).reconcile(full, slots);
    org.mockito.Mockito.verify(catalog).require("postgresql", "inst-1");
  }
}
