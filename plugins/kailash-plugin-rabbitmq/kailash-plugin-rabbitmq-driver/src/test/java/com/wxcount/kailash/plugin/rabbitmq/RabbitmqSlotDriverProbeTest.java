/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.rabbitmq;

import com.rabbitmq.http.client.domain.QueueInfo;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.plugin.rabbitmq.driver.RabbitmqAdmin;
import com.wxcount.kailash.plugin.rabbitmq.driver.RabbitmqPluginProperties;
import com.wxcount.kailash.plugin.rabbitmq.driver.RabbitmqSlotDriver;
import com.wxcount.kailash.plugin.rabbitmq.driver.RabbitmqTopologyApplier;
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
import com.wxcount.kailash.test.InMemoryCredentialGroupMembership;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RabbitmqSlotDriverProbeTest {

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
  private InstanceCatalog catalog;

  private AtomicInteger adminFactoryCalls;

  private RabbitmqSlotDriver driver;

  @BeforeEach
  void setUp() {
    admin = mock(RabbitmqAdmin.class);
    catalog = mock(InstanceCatalog.class);
    when(catalog.require("rabbitmq", INSTANCE_NAME)).thenReturn(INSTANCE_HANDLE);
    adminFactoryCalls = new AtomicInteger();
    driver =
        new RabbitmqSlotDriver(
            catalog,
            new InMemoryCredentialGroupMembership(),
            new RabbitmqPluginProperties(),
            new InMemorySnapshotStore(),
            h -> {
              adminFactoryCalls.incrementAndGet();
              return admin;
            },
            mock(RabbitmqTopologyApplier.class));
  }

  @Test
  void probeHealth_delegatesToProbe_upAndDown() {
    when(admin.vhostUp(VHOST)).thenReturn(true);
    ProbeResult.HealthProbe up = driver.probeHealth(slotWithVhost());
    assertThat(up.slotId()).isEqualTo(SLOT_ID);
    assertThat(up.status()).isEqualTo(SlotStatus.PROVISIONED);
    assertThat(up.healthDetail()).isEqualTo("UP");
    verify(catalog).require("rabbitmq", INSTANCE_NAME);

    when(admin.vhostUp(VHOST)).thenThrow(new RuntimeException("connection refused"));
    ProbeResult.HealthProbe down = driver.probeHealth(slotWithVhost());
    assertThat(down.healthDetail()).isEqualTo("DOWN");
  }

  @Test
  void probeStats_delegatesToProbe_countsQueuesAndMessages() {
    QueueInfo q1 = new QueueInfo();
    q1.setName("q1");
    q1.setTotalMessages(7);
    QueueInfo q2 = new QueueInfo();
    q2.setName("q2");
    q2.setTotalMessages(3);
    when(admin.listQueueDetails(VHOST)).thenReturn(List.of(q1, q2));

    ProbeResult.StatsProbe stats = driver.probeStats(slotWithVhost());

    assertThat(stats.slotId()).isEqualTo(SLOT_ID);
    assertThat(stats.docCount()).isEqualTo(2);
    assertThat(stats.sizeBytes()).isEqualTo("10");
    assertThat(stats.extra()).containsEntry("vhost", VHOST);
  }

  @Test
  void probeLogs_delegatesToProbe_emptyPage() {
    ProbeResult.LogsProbe probe = driver.probeLogs(shell(slotWithVhost()), 1, 10, "q");

    assertThat(probe.slotId()).isEqualTo(SLOT_ID);
    assertThat(probe.page()).isEqualTo(1);
    assertThat(probe.size()).isEqualTo(10);
    assertThat(probe.total()).isZero();
    assertThat(probe.entries()).isEmpty();
  }

  @Test
  void probeHealth_instanceNotRegistered_propagatesBadRequest() {
    when(catalog.require("rabbitmq", INSTANCE_NAME))
        .thenThrow(
            new BadRequestException(
                KailashErrorCode.INVALID_ARGUMENT,
                "instance rabbitmq/"
                    + INSTANCE_NAME
                    + " is not declared in this agent's"
                    + " configuration"));

    assertThatThrownBy(() -> driver.probeHealth(slotWithVhost()))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("not declared");
    assertThat(adminFactoryCalls.get()).isZero();
  }

  @Test
  void probeStats_instanceNotRegistered_propagatesBadRequest() {
    when(catalog.require("rabbitmq", INSTANCE_NAME))
        .thenThrow(
            new BadRequestException(
                KailashErrorCode.INVALID_ARGUMENT,
                "instance rabbitmq/"
                    + INSTANCE_NAME
                    + " is not declared in this agent's"
                    + " configuration"));

    assertThatThrownBy(() -> driver.probeStats(slotWithVhost()))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("not declared");
  }

  @Test
  void probeStats_nullBoundInstance_throwsInternalError() {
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
            null);

    assertThatThrownBy(() -> driver.probeStats(slot))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining(SLOT_ID)
        .hasMessageContaining("has no bound instance");
  }

  @Test
  void probeHealth_sameInstanceTwice_adminFactoryInvokedOnce() {
    driver.probeHealth(slotWithVhost());
    driver.probeHealth(slotWithVhost());

    assertThat(adminFactoryCalls.get())
        .as(
            "admin factory should be invoked exactly once per instance handle (cache hit on 2nd probe)")
        .isEqualTo(1);
  }

  @Test
  void probeInstanceHealth_delegatesToProbe_upAndDown() {
    InstanceHealth up = driver.probeInstanceHealth(INSTANCE_HANDLE);
    assertThat(up.up()).isTrue();

    doThrow(new RuntimeException("connection refused")).when(admin).checkHealthy();
    InstanceHealth down = driver.probeInstanceHealth(INSTANCE_HANDLE);
    assertThat(down.up()).isFalse();
    assertThat(down.detail()).contains("connection refused");
  }

  @Test
  void probeInstanceHealth_badRequest_propagates() {
    RabbitmqSlotDriver broken =
        new RabbitmqSlotDriver(
            catalog,
            new InMemoryCredentialGroupMembership(),
            new RabbitmqPluginProperties(),
            new InMemorySnapshotStore(),
            h -> {
              throw new BadRequestException(
                  KailashErrorCode.INVALID_ARGUMENT,
                  "rabbitmq instance registration data corrupted");
            },
            mock(RabbitmqTopologyApplier.class));

    assertThatThrownBy(() -> broken.probeInstanceHealth(INSTANCE_HANDLE))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("registration data corrupted");
  }

  private static Slot slotWithVhost() {
    return new Slot(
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
  }

  private static ShellRequest shell(Slot slot) {
    return new ShellRequest(
        slot.slotId(),
        slot.resourceName(),
        null,
        new ShellSpec(null, null, null, null, null, null),
        INSTANCE_HANDLE);
  }
}
