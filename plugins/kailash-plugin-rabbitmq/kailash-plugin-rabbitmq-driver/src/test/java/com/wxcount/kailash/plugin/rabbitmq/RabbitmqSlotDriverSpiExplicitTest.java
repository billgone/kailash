/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.rabbitmq;

import com.wxcount.kailash.plugin.rabbitmq.driver.RabbitmqAdmin;
import com.wxcount.kailash.plugin.rabbitmq.driver.RabbitmqPluginProperties;
import com.wxcount.kailash.plugin.rabbitmq.driver.RabbitmqSlotDriver;
import com.wxcount.kailash.plugin.rabbitmq.driver.RabbitmqTopologyApplier;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import com.wxcount.kailash.test.InMemoryCredentialGroupMembership;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RabbitmqSlotDriverSpiExplicitTest {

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

  private static final ShellRequest SHELL =
      new ShellRequest(
          "slot-1",
          "kg-abcdef01-x",
          null,
          new ShellSpec(null, null, null, null, null, null),
          INSTANCE_HANDLE);

  private static final SeedRequest SEED =
      new SeedRequest(
          "slot-1",
          "kg-abcdef01-x",
          new SlotCredentials("u", "p", null),
          new RabbitmqConnection("amqp", "ut", 5672, "kg-abcdef01-x", null),
          INSTANCE_HANDLE);

  private static RabbitmqSlotDriver newDriver() {
    InstanceCatalog catalog = mock(InstanceCatalog.class);
    when(catalog.require("rabbitmq", INSTANCE_NAME)).thenReturn(INSTANCE_HANDLE);
    return new RabbitmqSlotDriver(
        catalog,
        new InMemoryCredentialGroupMembership(),
        new RabbitmqPluginProperties(),
        new InMemorySnapshotStore(),
        h -> mock(RabbitmqAdmin.class),
        mock(RabbitmqTopologyApplier.class));
  }

  @Test
  void restoreCrossNamespace_shell_delegatesToSameImplementation() {
    RabbitmqSlotDriver spyDriver = spy(newDriver());
    doNothing().when(spyDriver).restoreSameNamespace(any(ShellRequest.class), anyString());

    assertThatCode(() -> spyDriver.restoreCrossNamespace(SHELL, "ref-1"))
        .as("cross admin step no longer throws UOE (definitions-aligned implementation landed)")
        .doesNotThrowAnyException();

    verify(spyDriver).restoreSameNamespace(SHELL, "ref-1");
  }

  @Test
  void restoreCrossNamespace_seed_delegatesToSameImplementation() {
    RabbitmqSlotDriver spyDriver = spy(newDriver());
    doNothing().when(spyDriver).restoreSameNamespace(any(SeedRequest.class), anyString());

    assertThatCode(() -> spyDriver.restoreCrossNamespace(SEED, "ref-1"))
        .as("cross slot step no longer throws UOE (definitions-aligned implementation landed)")
        .doesNotThrowAnyException();

    verify(spyDriver).restoreSameNamespace(SEED, "ref-1");
  }

  @Test
  void acquireWithSnapshot_composesAcquireThenCrossSteps() {
    RabbitmqSlotDriver spyDriver = spy(newDriver());
    AcquireResult out = new AcquireResult(new SlotCredentials("u", "p", null), "kg-abcdef01-x");
    doReturn(out).when(spyDriver).acquire(any());
    doNothing().when(spyDriver).restoreCrossNamespace(any(ShellRequest.class), anyString());
    doNothing().when(spyDriver).restoreCrossNamespace(any(SeedRequest.class), anyString());

    AcquireResult result = spyDriver.acquireWithSnapshot(SHELL, null, "ref-1");

    assertThat(result).isSameAs(out);
    org.mockito.InOrder order = Mockito.inOrder(spyDriver);
    order.verify(spyDriver).acquire(same(SHELL));
    order.verify(spyDriver).restoreCrossNamespace(any(ShellRequest.class), eq("ref-1"));
    order.verify(spyDriver).restoreCrossNamespace(any(SeedRequest.class), eq("ref-1"));

    verify(spyDriver, never()).provision( any(), any());

  }
}
