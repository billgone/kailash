/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.rabbitmq;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.plugin.rabbitmq.RabbitmqSeedSpec.BindingDecl;
import com.wxcount.kailash.plugin.rabbitmq.RabbitmqSeedSpec.ExchangeDecl;
import com.wxcount.kailash.plugin.rabbitmq.RabbitmqSeedSpec.QueueDecl;
import com.wxcount.kailash.plugin.rabbitmq.driver.RabbitmqAdmin;
import com.wxcount.kailash.plugin.rabbitmq.driver.RabbitmqPluginProperties;
import com.wxcount.kailash.plugin.rabbitmq.driver.RabbitmqSlotDriver;
import com.wxcount.kailash.plugin.rabbitmq.driver.RabbitmqTopology;
import com.wxcount.kailash.plugin.rabbitmq.driver.RabbitmqTopologyApplier;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import com.wxcount.kailash.test.InMemoryCredentialGroupMembership;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class RabbitmqSlotDriverSnapshotTest {

  private static final String SLOT_ID = "slot-aaaabbbbccccddddeeeeffff00001111";
  private static final String INSTANCE_NAME = "ut-rabbitmq";
  private static final String VHOST = "kg-aaaabbbb";

  private static final InstanceHandle INSTANCE_HANDLE =
      new InstanceHandle(
          INSTANCE_NAME,
          "rabbitmq",
          null,
          "amqp://ut:5672",
          "http://ut:15672",
          new SlotCredentials("admin", "adminpass", null),
          Map.of());
  private static final InstanceDescriptor INSTANCE =
      new InstanceDescriptor(
          INSTANCE_NAME, "rabbitmq", null, "amqp://ut:5672", "http://ut:15672", true, 0L, 1, null);

  private RabbitmqAdmin admin;
  private RabbitmqTopologyApplier applier;
  private RabbitmqSlotDriver driver;

  @BeforeEach
  void setUp() {
    admin = mock(RabbitmqAdmin.class);
    applier = mock(RabbitmqTopologyApplier.class);
    InstanceCatalog catalog = mock(InstanceCatalog.class);
    when(catalog.require("rabbitmq", INSTANCE_NAME)).thenReturn(INSTANCE_HANDLE);
    driver =
        new RabbitmqSlotDriver(
            catalog,
            new InMemoryCredentialGroupMembership(),
            new RabbitmqPluginProperties(),
            new InMemorySnapshotStore(),
            h -> admin,
            applier);
  }

  @Test
  void provision_nullOrEmptySeed_noop() {
    Slot slot = acquireOk();
    clearInvocations(admin);
    driver.provision(seedReq(slot), null);
    driver.provision(seedReq(slot), new RabbitmqSeedPayload(List.of(), List.of(), List.of()));
    verifyNoInteractions(admin);
  }

  @Test
  void provision_wrongSeedType_internalError() {
    Slot slot = acquireOk();
    SeedPayload wrongPayload = mock(SeedPayload.class);

    assertThatThrownBy(() -> driver.provision(seedReq(slot), wrongPayload))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("SeedPayload must be RabbitmqSeedPayload");
  }

  @Test
  void provision_withSeed_declaresViaApplier_noManagementPlaneInteraction() throws Exception {
    Slot slot = acquireOk();
    RabbitmqSeedPayload seed =
        new RabbitmqSeedPayload(
            List.of(new ExchangeDecl("ex1", "topic", true, Map.of())),
            List.of(new QueueDecl("q1", true, false, false, Map.of())),
            List.of(new BindingDecl("ex1", "q1", "k.#", Map.of())));

    clearInvocations(admin);

    driver.provision(seedReq(slot), seed);

    verify(applier)
        .apply(
            eq(seedReq(slot)),
            eq(
                new RabbitmqTopology(
                    List.of(
                        new RabbitmqTopology.ExchangeDecl(
                            "ex1", "topic", true, false, false, Map.of())),
                    List.of(new RabbitmqTopology.QueueDecl("q1", true, false, false, Map.of())),
                    List.of(new RabbitmqTopology.BindingDecl("ex1", "q1", "k.#", Map.of())))));
    verifyNoInteractions(admin);
  }

  @Test
  void provision_failure_throws_noDriverSideCleanup() throws Exception {
    Slot slot = acquireOk();
    RabbitmqSeedPayload seed =
        new RabbitmqSeedPayload(
            List.of(new ExchangeDecl("ex1", "topic", true, Map.of())), List.of(), List.of());
    doThrow(new java.io.IOException("amqp down")).when(applier).apply(any(), any());

    assertThatThrownBy(() -> driver.provision(seedReq(slot), seed))
        .isInstanceOf(InternalErrorException.class);

    verify(admin, never()).deleteVhostIfExists( anyString());

    verify(admin, never()).deleteUserIfExists( anyString());

  }

  @Test
  void provision_runtimeFailure_isRethrownUnchanged() throws Exception {
    Slot slot = acquireOk();
    RabbitmqSeedPayload seed =
        new RabbitmqSeedPayload(
            List.of(new ExchangeDecl("ex1", "topic", true, Map.of())), List.of(), List.of());
    IllegalStateException failure = new IllegalStateException("amqp runtime failure");
    doThrow(failure).when(applier).apply(any(), any());

    assertThatThrownBy(() -> driver.provision(seedReq(slot), seed)).isSameAs(failure);
  }

  @Test
  void snapshotThenRestore_adminStepClearsCurrentTopology_slotStepReplaysSnapshotViaApplier()
      throws Exception {
    Slot slot = acquireOk();

    when(admin.listDeclaredExchanges(VHOST))
        .thenReturn(
            List.of(
                new RabbitmqTopology.ExchangeDecl("ex1", "topic", true, false, false, Map.of())));
    when(admin.listDeclaredQueues(VHOST))
        .thenReturn(List.of(new RabbitmqTopology.QueueDecl("q1", true, false, false, Map.of())));
    when(admin.listDeclaredBindings(VHOST))
        .thenReturn(List.of(new RabbitmqTopology.BindingDecl("ex1", "q1", "k.#", Map.of())));
    String ref = driver.snapshot(shell(slot));
    assertThat(ref).startsWith("rabbitmq-snap-");

    when(admin.listDeclaredQueues(VHOST))
        .thenReturn(
            List.of(
                new RabbitmqTopology.QueueDecl("q1", true, false, false, Map.of()),
                new RabbitmqTopology.QueueDecl("q2", true, false, false, Map.of())));
    when(admin.listDeclaredExchanges(VHOST))
        .thenReturn(
            List.of(
                new RabbitmqTopology.ExchangeDecl("ex1", "topic", true, false, false, Map.of()),
                new RabbitmqTopology.ExchangeDecl("ex2", "direct", true, false, false, Map.of())));

    driver.restoreSameNamespace(shell(slot), ref);

    InOrder order = inOrder(admin);

    order.verify(admin).deleteQueue(VHOST, "q1");
    order.verify(admin).deleteQueue(VHOST, "q2");
    order.verify(admin).deleteExchange(VHOST, "ex1");
    order.verify(admin).deleteExchange(VHOST, "ex2");

    clearInvocations(admin);
    driver.restoreSameNamespace(seedReq(slot), ref);
    verify(applier)
        .apply(
            eq(seedReq(slot)),
            eq(
                new RabbitmqTopology(
                    List.of(
                        new RabbitmqTopology.ExchangeDecl(
                            "ex1", "topic", true, false, false, Map.of())),
                    List.of(new RabbitmqTopology.QueueDecl("q1", true, false, false, Map.of())),
                    List.of(new RabbitmqTopology.BindingDecl("ex1", "q1", "k.#", Map.of())))));
    verifyNoInteractions(admin);
  }

  @Test
  void restoreCrossNamespace_shell_sharesSameAdminStepClearTopology() {
    Slot slot = acquireOk();
    when(admin.listDeclaredQueues(VHOST)).thenReturn(List.of());
    when(admin.listDeclaredExchanges(VHOST)).thenReturn(List.of());
    when(admin.listDeclaredBindings(VHOST)).thenReturn(List.of());
    String ref = driver.snapshot(shell(slot));

    driver.restoreCrossNamespace(shell(slot), ref);

    verify(admin, never()).deleteQueue( anyString(), anyString());

    verify(admin, never()).deleteExchange( anyString(), anyString());

  }

  @Test
  void restoreCrossNamespace_shell_clearsExistingTopologyInSameOrder() {
    Slot slot = acquireOk();
    when(admin.listDeclaredQueues(VHOST))
        .thenReturn(List.of(new RabbitmqTopology.QueueDecl("q1", true, false, false, Map.of())));
    when(admin.listDeclaredExchanges(VHOST))
        .thenReturn(
            List.of(
                new RabbitmqTopology.ExchangeDecl("ex1", "topic", true, false, false, Map.of())));
    when(admin.listDeclaredBindings(VHOST)).thenReturn(List.of());
    String ref = driver.snapshot(shell(slot));

    driver.restoreCrossNamespace(shell(slot), ref);

    InOrder order = inOrder(admin);
    order.verify(admin).deleteQueue(VHOST, "q1");
    order.verify(admin).deleteExchange(VHOST, "ex1");
  }

  @Test
  void restoreCrossNamespace_seed_replaysSnapshotViaApplier_noManagementPlaneInteraction()
      throws Exception {
    Slot slot = acquireOk();
    when(admin.listDeclaredExchanges(VHOST))
        .thenReturn(
            List.of(
                new RabbitmqTopology.ExchangeDecl("ex1", "topic", true, false, false, Map.of())));
    when(admin.listDeclaredQueues(VHOST)).thenReturn(List.of());
    when(admin.listDeclaredBindings(VHOST)).thenReturn(List.of());
    String ref = driver.snapshot(shell(slot));
    clearInvocations(admin);

    driver.restoreCrossNamespace(seedReq(slot), ref);
    verify(applier)
        .apply(
            eq(seedReq(slot)),
            eq(
                new RabbitmqTopology(
                    List.of(
                        new RabbitmqTopology.ExchangeDecl(
                            "ex1", "topic", true, false, false, Map.of())),
                    List.of(),
                    List.of())));
    verifyNoInteractions(admin);
  }

  @Test
  void restoreSameNamespace_seed_applierFails_internalErrorRestoreFailed() throws Exception {
    Slot slot = acquireOk();
    when(admin.listDeclaredExchanges(VHOST)).thenReturn(List.of());
    when(admin.listDeclaredQueues(VHOST)).thenReturn(List.of());
    when(admin.listDeclaredBindings(VHOST)).thenReturn(List.of());
    String ref = driver.snapshot(shell(slot));
    doThrow(new java.io.IOException("amqp down")).when(applier).apply(any(), any());

    assertThatThrownBy(() -> driver.restoreSameNamespace(seedReq(slot), ref))
        .isInstanceOf(InternalErrorException.class)
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.RESTORE_FAILED);
  }

  @Test
  void restore_unknownRef_badRequest() {
    Slot slot = acquireOk();
    assertThatThrownBy(() -> driver.restoreSameNamespace(shell(slot), "rabbitmq-snap-missing"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("snapshot does not exist")
        .hasMessageContaining("rabbitmq-snap-missing");
  }

  @Test
  void restore_corruptPayload_internalErrorRestoreFailed() {
    InMemorySnapshotStore corruptStore = new InMemorySnapshotStore();
    corruptStore.save("rabbitmq-snap-corrupt", new byte[] {1, 2, 3});
    InstanceCatalog corruptCatalog = mock(InstanceCatalog.class);
    when(corruptCatalog.require("rabbitmq", INSTANCE_NAME)).thenReturn(INSTANCE_HANDLE);
    RabbitmqSlotDriver corruptDriver =
        new RabbitmqSlotDriver(
            corruptCatalog,
            new InMemoryCredentialGroupMembership(),
            new RabbitmqPluginProperties(),
            corruptStore,
            h -> admin,
            mock(RabbitmqTopologyApplier.class));
    Slot slot =
        new Slot(
            SLOT_ID,
            "rabbitmq",
            VHOST,
            null,
            null,
            null,
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            INSTANCE);

    assertThatThrownBy(
            () -> corruptDriver.restoreSameNamespace(shell(slot), "rabbitmq-snap-corrupt"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("snapshot payload corrupt or unreadable")
        .extracting(e -> ((InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.RESTORE_FAILED);
  }

  private Slot acquireOk() {
    Slot slot =
        new Slot(
            SLOT_ID,
            "rabbitmq",
            null,
            null,
            null,
            null,
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            INSTANCE);
    AcquireResult result = driver.acquire(shell(slot, new RabbitmqSlotSpec(null, null)));
    return new Slot(
        SLOT_ID,
        "rabbitmq",
        result.resourceName(),
        null,
        null,
        result.credentials(),
        SlotStatus.PROVISIONED,
        null,
        null,
        null,
        null,
        INSTANCE);
  }

  private static ShellRequest shell(Slot slot, RabbitmqSlotSpec spec) {
    return new ShellRequest(
        slot.slotId(),
        slot.resourceName(),
        slot.credentials() == null ? null : slot.credentials().username(),
        RabbitmqSpecTranslator.toShellSpec(spec),
        INSTANCE_HANDLE);
  }

  private static ShellRequest shell(Slot slot) {
    return new ShellRequest(
        slot.slotId(),
        slot.resourceName(),
        slot.credentials() == null ? null : slot.credentials().username(),
        new ShellSpec(null, null, null, null, null, null),
        INSTANCE_HANDLE);
  }

  private static SeedRequest seedReq(Slot slot) {
    return new SeedRequest(
        slot.slotId(),
        slot.resourceName(),
        slot.credentials(),
        new RabbitmqConnection("amqp", "127.0.0.1", 1, slot.resourceName(), null),
        INSTANCE_HANDLE);
  }
}
