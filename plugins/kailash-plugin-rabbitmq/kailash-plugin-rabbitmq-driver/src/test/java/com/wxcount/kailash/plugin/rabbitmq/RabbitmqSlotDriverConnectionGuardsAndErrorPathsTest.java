/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.rabbitmq;

import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.plugin.rabbitmq.driver.RabbitmqAdmin;
import com.wxcount.kailash.plugin.rabbitmq.driver.RabbitmqPluginProperties;
import com.wxcount.kailash.plugin.rabbitmq.driver.RabbitmqSlotDriver;
import com.wxcount.kailash.plugin.rabbitmq.driver.RabbitmqTopologyApplier;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import com.wxcount.kailash.test.InMemoryCredentialGroupMembership;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.Mockito;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RabbitmqSlotDriverConnectionGuardsAndErrorPathsTest {

  private static final String SLOT_ID = "slot-aaaabbbbccccddddeeeeffff00001111";
  private static final String DERIVED_HEX = "aaaabbbb";
  private static final String INSTANCE_NAME = "ut-rabbitmq";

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
  private InMemoryCredentialGroupMembership groupMembership;
  private RabbitmqSlotDriver driver;

  @BeforeEach
  void setUp() {
    admin = mock(RabbitmqAdmin.class);
    groupMembership = new InMemoryCredentialGroupMembership();
    InstanceCatalog catalog = mock(InstanceCatalog.class);
    when(catalog.require("rabbitmq", INSTANCE_NAME)).thenReturn(INSTANCE_HANDLE);
    driver =
        new RabbitmqSlotDriver(
            catalog,
            groupMembership,
            new RabbitmqPluginProperties(),
            new InMemorySnapshotStore(),
            h -> admin,
            mock(RabbitmqTopologyApplier.class));
  }

  @AfterEach
  void tearDown() {
    AuthContext.clear();
  }

  @Test
  @DisplayName("deprovision 组归零删 user 失败 → DEPROVISION_FAILED（vhost 已删、leave 已完成）")
  void deprovision_deleteUserThrows_propagatesInternalError() {
    AcquireResult result = driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), spec()));
    doThrow(new RuntimeException("broker down")).when(admin).deleteUserIfExists(anyString());

    assertThatThrownBy(() -> driver.deprovision(shell(persistedSlot(SLOT_ID, result))))
        .isInstanceOf(InternalErrorException.class);
  }

  @Test
  @DisplayName("deprovision 组行缺失恢复路径：幂等删 user；删除再失败 → DEPROVISION_FAILED 不遮恢复语义")
  void deprovision_groupRowMissing_recoveryDeleteThrows_propagatesInternalError() {
    RabbitmqSlotDriver restarted =
        new RabbitmqSlotDriver(
            catalogFor(INSTANCE_HANDLE),
            new InMemoryCredentialGroupMembership(),
            new RabbitmqPluginProperties(),
            new InMemorySnapshotStore(),
            h -> admin,
            mock(RabbitmqTopologyApplier.class));
    doThrow(new RuntimeException("broker down")).when(admin).deleteUserIfExists(anyString());
    Slot slot =
        new Slot(
            SLOT_ID,
            "rabbitmq",
            "kg-" + DERIVED_HEX,
            null,
            null,
            new SlotCredentials("ku_" + DERIVED_HEX, "pw", null),
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            INSTANCE);

    assertThatThrownBy(() -> restarted.deprovision(shell(slot)))
        .isInstanceOf(InternalErrorException.class);
  }

  @Test
  @DisplayName("snapshot 管理面异常 → SNAPSHOT_FAILED 包装（InternalErrorException）")
  void snapshot_adminFailure_wrappedAsSnapshotFailed() {
    AcquireResult result = driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), spec()));
    doThrow(new RuntimeException("management api down"))
        .when(admin)
        .listDeclaredExchanges(anyString());

    assertThatThrownBy(() -> driver.snapshot(shell(persistedSlot(SLOT_ID, result))))
        .isInstanceOf(InternalErrorException.class);
  }

  @Test
  @DisplayName("restore(admin 步) 管理面异常 → RESTORE_FAILED 包装")
  void restore_adminStepFailure_wrappedAsRestoreFailed() {
    AcquireResult result = driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), spec()));
    String ref = driver.snapshot(shell(persistedSlot(SLOT_ID, result)));
    doThrow(new RuntimeException("management api down"))
        .when(admin)
        .listDeclaredQueues(anyString());

    assertThatThrownBy(
            () -> driver.restoreSameNamespace(shell(persistedSlot(SLOT_ID, result)), ref))
        .isInstanceOf(InternalErrorException.class);
  }

  @Test
  @DisplayName("acquire 拓扑失败回滚：vhost/user 删除再抛只留痕不遮原始失败，组行回收")
  void acquire_rollbackCleanupThrows_originalFailurePropagates() {
    doThrow(new RuntimeException("permission grant boom"))
        .when(admin)
        .grantFullPermissions(anyString(), anyString());
    doThrow(new RuntimeException("vhost cleanup boom"))
        .when(admin)
        .deleteVhostIfExists(anyString());
    doThrow(new RuntimeException("user cleanup boom")).when(admin).deleteUserIfExists(anyString());

    assertThatThrownBy(() -> driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), spec())))
        .isInstanceOf(InternalErrorException.class);

    InOrder order = inOrder(admin);
    order.verify(admin).deleteVhostIfExists("kg-" + DERIVED_HEX);
    order.verify(admin).deleteUserIfExists("ku_" + DERIVED_HEX);
    assertThat(groupMembership.events()).isEmpty();
  }

  private InstanceCatalog catalogFor(InstanceHandle handle) {
    InstanceCatalog catalog = mock(InstanceCatalog.class);
    Mockito.<InstanceHandle>when(catalog.require("rabbitmq", INSTANCE_NAME)).thenReturn(handle);
    return catalog;
  }

  private RabbitmqSlotSpec spec() {
    return new RabbitmqSlotSpec(null, null);
  }

  private Slot newSlot(String id, String resourceName) {
    return new Slot(
        id,
        "rabbitmq",
        resourceName,
        null,
        null,
        null,
        SlotStatus.PROVISIONED,
        null,
        null,
        null,
        null,
        INSTANCE);
  }

  private Slot persistedSlot(String id, AcquireResult result) {
    return new Slot(
        id,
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

  private ShellRequest shell(Slot slot) {
    return new ShellRequest(
        slot.slotId(),
        slot.resourceName(),
        slot.credentials() == null ? null : slot.credentials().username(),
        RabbitmqSpecTranslator.toShellSpec(new RabbitmqSlotSpec(null, null)),
        INSTANCE_HANDLE);
  }

  private ShellRequest shell(Slot slot, RabbitmqSlotSpec spec) {
    return new ShellRequest(
        slot.slotId(),
        slot.resourceName(),
        slot.credentials() == null ? null : slot.credentials().username(),
        RabbitmqSpecTranslator.toShellSpec(spec),
        INSTANCE_HANDLE);
  }
}
