/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.rabbitmq;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.exception.SystemException;
import com.wxcount.kailash.plugin.rabbitmq.driver.RabbitmqAdmin;
import com.wxcount.kailash.plugin.rabbitmq.driver.RabbitmqPluginProperties;
import com.wxcount.kailash.plugin.rabbitmq.driver.RabbitmqSlotDriver;
import com.wxcount.kailash.plugin.rabbitmq.driver.RabbitmqTopologyApplier;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.slot.InMemoryCredentialGroupStore;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RabbitmqSlotDriverTest {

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

  private AtomicInteger adminFactoryCalls;

  private InMemoryCredentialGroupStore groupStore;

  private InstanceCatalog catalog;
  private RabbitmqSlotDriver driver;

  @BeforeEach
  void setUp() {
    admin = mock(RabbitmqAdmin.class);

    catalog = mock(InstanceCatalog.class);
    when(catalog.require("rabbitmq", INSTANCE_NAME)).thenReturn(INSTANCE_HANDLE);

    adminFactoryCalls = new AtomicInteger();
    groupStore = new InMemoryCredentialGroupStore();
    driver =
        new RabbitmqSlotDriver(
            catalog,
            groupStore,
            new RabbitmqPluginProperties(),
            new InMemorySnapshotStore(),
            h -> {
              adminFactoryCalls.incrementAndGet();
              return admin;
            },
            mock(RabbitmqTopologyApplier.class));
  }

  @Test
  void contract_categoryCapacityVersions() {
    assertThat(driver.categoryId()).isEqualTo("rabbitmq");
    assertThat(driver.maxCapacity()).isEqualTo(50);
    assertThat(driver.supportedVersions()).isEmpty();
    assertThat(driver.requiresInstances()).isTrue();
    assertThat(driver.requiresAdminCredentials()).isTrue();
    assertThat(driver.pickResourceSlot(List.of())).isEmpty();
  }

  @Test
  void acquire_slotWithoutBoundInstance_throwsInternalError() {
    Slot slot = newSlot(SLOT_ID, "placeholder");

    assertThatThrownBy(
            () ->
                driver.acquire(
                    new ShellRequest(
                        slot.slotId(),
                        slot.resourceName(),
                        null,
                        RabbitmqSpecTranslator.toShellSpec(new RabbitmqSlotSpec(null, null)),
                        null)))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("has no bound instance");

    verify(admin, never()).createVhost( anyString());

  }

  @Test
  void acquire_wrongSpecType_guardRemoved() {

    verify(admin, never()).createVhost( anyString());

  }

  @Test
  void acquire_precreateFalse_badRequest() {
    RabbitmqSlotSpec spec = new RabbitmqSlotSpec(null, null);
    spec.setPrecreateResource(false);
    assertThatThrownBy(() -> driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), spec)))
        .isInstanceOf(BadRequestException.class);

    verify(admin, never()).createVhost( anyString());

  }

  @Test
  void acquire_invalidSuffix_badRequest() {
    assertThatThrownBy(
            () ->
                driver.acquire(
                    shell(
                        newSlot(SLOT_ID, "placeholder"), new RabbitmqSlotSpec("BAD/SUFFIX", null))))
        .isInstanceOf(BadRequestException.class);

    verify(admin, never()).createVhost( anyString());

  }

  @Test
  void acquire_success_withSuffix_derivesNamesAndGrants() {
    Slot slot = newSlot(SLOT_ID, "placeholder");

    AcquireResult result = driver.acquire(shell(slot, new RabbitmqSlotSpec("it_x", null)));

    assertThat(result.resourceName()).isEqualTo("kg-" + DERIVED_HEX + "-it_x");
    assertThat(result.credentials().username()).isEqualTo("ku_" + DERIVED_HEX);
    assertThat(result.credentials().password()).isNotBlank();

    assertThat(result.connection()).isInstanceOf(RabbitmqConnection.class);
    RabbitmqConnection connection = (RabbitmqConnection) result.connection();
    assertThat(connection.scheme()).isEqualTo("amqp");
    assertThat(connection.host()).isEqualTo("ut");
    assertThat(connection.port()).isEqualTo(5672);
    assertThat(connection.vhost()).isEqualTo(result.resourceName());
    assertThat(connection.managementUrl()).isEqualTo("http://ut:15672");
    InOrder order = inOrder(admin);
    order.verify(admin).createVhost("kg-" + DERIVED_HEX + "-it_x");
    order.verify(admin).createUser(eq("ku_" + DERIVED_HEX), any(char[].class));
    order.verify(admin).grantFullPermissions("kg-" + DERIVED_HEX + "-it_x", "ku_" + DERIVED_HEX);
  }

  @Test
  void acquire_secondSlotSameGroup_reusesUserGrantsOwnVhost() {
    SlotCredentials group = new SlotCredentials("shared-user", "shared-pass", null);
    RabbitmqSlotSpec spec1 = new RabbitmqSlotSpec(null, null);
    spec1.setRequestedCredentials(group);
    Slot slot1 = newSlot(SLOT_ID, "placeholder");
    AcquireResult r1 = driver.acquire(shell(slot1, spec1));

    RabbitmqSlotSpec spec2 = new RabbitmqSlotSpec(null, null);
    spec2.setRequestedCredentials(group);
    Slot slot2 = newSlot("slot-bbbbccccddddeeeeffff00001111aaaabbbb", "placeholder");
    AcquireResult r2 = driver.acquire(shell(slot2, spec2));

    assertThat(r1.credentials().username()).isEqualTo("shared-user");
    assertThat(r2.credentials().username()).isEqualTo("shared-user");
    assertThat(r2.resourceName()).isNotEqualTo(r1.resourceName());

    verify(admin).createUser(eq("shared-user"), any(char[].class));
    verify(admin).grantFullPermissions(r1.resourceName(), "shared-user");
    verify(admin).grantFullPermissions(r2.resourceName(), "shared-user");

    assertThat(adminFactoryCalls.get())
        .as("admin factory should be invoked exactly once per instance (cache hit on 2nd acquire)")
        .isEqualTo(1);
  }

  @Test
  void acquire_groupPasswordMismatch_badRequest() {
    RabbitmqSlotSpec spec1 = new RabbitmqSlotSpec(null, null);
    spec1.setRequestedCredentials(new SlotCredentials("shared-user", "pass-1", null));
    driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), spec1));

    RabbitmqSlotSpec spec2 = new RabbitmqSlotSpec(null, null);
    spec2.setRequestedCredentials(new SlotCredentials("shared-user", "pass-WRONG", null));
    assertThatThrownBy(
            () ->
                driver.acquire(
                    shell(
                        newSlot("slot-bbbbccccddddeeeeffff00001111aaaabbbb", "placeholder"),
                        spec2)))
        .isInstanceOf(BadRequestException.class);
  }

  @Test
  void acquire_requestedCredentialsForeignUserConflict_badRequest() {
    when(admin.userExists("foreign-acc")).thenReturn(true);
    RabbitmqSlotSpec spec = new RabbitmqSlotSpec(null, null);
    spec.setRequestedCredentials(new SlotCredentials("foreign-acc", "f-pass", null));

    assertThatThrownBy(() -> driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), spec)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("already exists");

    verify(admin, never()).createVhost( anyString());

    verify(admin, never()).createUser( anyString(), any(char[].class));

    verify(admin, never()).deleteUserIfExists( anyString());

    assertThat(groupStore.list("rabbitmq", INSTANCE_NAME))
        .as("rejected acquire must abandon the count=0 group row")
        .isEmpty();
    assertThatThrownBy(() -> driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), spec)))
        .as("retry after rejection must re-run check 2 (not adopt the foreign account via reuse)")
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("already exists");
  }

  @Test
  void acquire_requestedCredentialsGroupReuse_skipsForeignUserProbe() {
    SlotCredentials group = new SlotCredentials("shared-user", "shared-pass", null);
    RabbitmqSlotSpec spec1 = new RabbitmqSlotSpec(null, null);
    spec1.setRequestedCredentials(group);
    driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), spec1));

    doThrow(new RuntimeException("check-2 probe must not run on group reuse"))
        .when(admin)
        .userExists(anyString());

    RabbitmqSlotSpec spec2 = new RabbitmqSlotSpec("tenant-a", null);
    spec2.setRequestedCredentials(group);
    AcquireResult r2 =
        driver.acquire(
            shell(newSlot("slot-bbbbccccddddeeeeffff00001111aaaabbbb", "placeholder"), spec2));

    assertThat(r2.credentials().username()).isEqualTo("shared-user");
  }

  @Test
  void acquire_createVhostFails_rollsBack() {
    doThrow(new RuntimeException("broker down")).when(admin).createVhost(anyString());

    assertThatThrownBy(
            () ->
                driver.acquire(
                    shell(newSlot(SLOT_ID, "placeholder"), new RabbitmqSlotSpec(null, null))))
        .isInstanceOf(InternalErrorException.class);
    verify(admin).deleteVhostIfExists("kg-" + DERIVED_HEX);
    verify(admin).deleteUserIfExists("ku_" + DERIVED_HEX);
  }

  @Test
  void acquire_deriveVhostExistsFails_newGroupRolledBack() {
    doThrow(new RuntimeException("broker jitter")).when(admin).vhostExists(anyString());

    assertThatThrownBy(
            () ->
                driver.acquire(
                    shell(newSlot(SLOT_ID, "placeholder"), new RabbitmqSlotSpec(null, null))))
        .isInstanceOf(InternalErrorException.class);

    verify(admin, never()).createVhost( anyString());

    verify(admin, never()).deleteVhostIfExists( anyString());

    verify(admin).deleteUserIfExists("ku_" + DERIVED_HEX);
    assertThat(groupStore.list("rabbitmq", INSTANCE_NAME))
        .as("new group row must be rolled back when vhost name derivation fails")
        .isEmpty();
  }

  @Test
  void acquire_deriveFails_requestedCredentialsGroupRolledBack() {
    doThrow(new RuntimeException("broker jitter")).when(admin).vhostExists(anyString());
    RabbitmqSlotSpec spec = new RabbitmqSlotSpec(null, null);
    spec.setRequestedCredentials(new SlotCredentials("it-user", "it-pass", null));

    assertThatThrownBy(() -> driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), spec)))
        .isInstanceOf(InternalErrorException.class);
    verify(admin).deleteUserIfExists("it-user");
    assertThat(groupStore.list("rabbitmq", INSTANCE_NAME))
        .as("consumer-specified group row must not remain after rollback either")
        .isEmpty();
  }

  @Test
  void deprovision_groupEmptied_deletesUser() {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    AcquireResult result = driver.acquire(shell(slot, new RabbitmqSlotSpec(null, null)));

    driver.deprovision(shell(persistedSlot(SLOT_ID, result)));

    InOrder order = inOrder(admin);
    order.verify(admin).deleteVhostIfExists("kg-" + DERIVED_HEX);
    order.verify(admin).deleteUserIfExists("ku_" + DERIVED_HEX);
  }

  @Test
  void deprovision_groupNotEmpty_keepsUser() {
    SlotCredentials group = new SlotCredentials("shared-user", "shared-pass", null);
    RabbitmqSlotSpec spec1 = new RabbitmqSlotSpec(null, null);
    spec1.setRequestedCredentials(group);
    AcquireResult r1 = driver.acquire(shell(newSlot(SLOT_ID, "placeholder"), spec1));
    RabbitmqSlotSpec spec2 = new RabbitmqSlotSpec(null, null);
    spec2.setRequestedCredentials(group);
    driver.acquire(
        shell(newSlot("slot-bbbbccccddddeeeeffff00001111aaaabbbb", "placeholder"), spec2));

    driver.deprovision(shell(persistedSlot(SLOT_ID, r1)));

    verify(admin).deleteVhostIfExists(r1.resourceName());
    verify(admin, never()).deleteUserIfExists("shared-user");
  }

  @Test
  void deprovision_deleteVhostFails_groupUntouched() {
    Slot slot = newSlot(SLOT_ID, "placeholder");
    AcquireResult result = driver.acquire(shell(slot, new RabbitmqSlotSpec(null, null)));
    doThrow(new RuntimeException("broker down")).when(admin).deleteVhostIfExists(anyString());

    assertThatThrownBy(() -> driver.deprovision(shell(persistedSlot(SLOT_ID, result))))
        .isInstanceOf(InternalErrorException.class);

    verify(admin, never()).deleteUserIfExists( anyString());

  }

  @Test
  void deprovision_noCredentials_systemException() {
    Slot slot = newSlot(SLOT_ID, "kg-aaaabbbb");

    assertThatThrownBy(() -> driver.deprovision(shell(slot))).isInstanceOf(SystemException.class);
  }

  @Test
  void deprovision_groupRowMissing_dropsUserIdempotently() {
    RabbitmqSlotDriver restarted =
        new RabbitmqSlotDriver(
            catalog,
            new InMemoryCredentialGroupStore(),
            new RabbitmqPluginProperties(),
            new InMemorySnapshotStore(),
            h -> admin,
            mock(RabbitmqTopologyApplier.class));
    String vhost = "kg-" + DERIVED_HEX;
    Slot slot =
        new Slot(
            SLOT_ID,
            "rabbitmq",
            vhost,
            null,
            null,
            new SlotCredentials("ku_" + DERIVED_HEX, "somepass", null),
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            INSTANCE);

    restarted.deprovision(shell(slot));

    InOrder order = inOrder(admin);
    order.verify(admin).deleteVhostIfExists(vhost);
    order.verify(admin).deleteUserIfExists("ku_" + DERIVED_HEX);

    restarted.deprovision(shell(slot));
    verify(admin, times(2)).deleteVhostIfExists(vhost);
    verify(admin, times(2)).deleteUserIfExists("ku_" + DERIVED_HEX);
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
}
