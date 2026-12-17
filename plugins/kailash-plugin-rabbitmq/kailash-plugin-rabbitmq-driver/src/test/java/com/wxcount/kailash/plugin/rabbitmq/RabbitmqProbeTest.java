/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.rabbitmq;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.rabbitmq.http.client.domain.QueueInfo;
import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.SystemException;
import com.wxcount.kailash.plugin.rabbitmq.driver.RabbitmqAdmin;
import com.wxcount.kailash.plugin.rabbitmq.driver.RabbitmqProbe;
import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.InstanceHealth;
import com.wxcount.kailash.sdk.dto.ProbeResult;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RabbitmqProbeTest {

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

  private ListAppender<ILoggingEvent> logEvents;

  private Logger probeLogger;

  @BeforeEach
  void setUp() {
    admin = mock(RabbitmqAdmin.class);
    probeLogger = (Logger) LoggerFactory.getLogger(RabbitmqProbe.class);
    logEvents = new ListAppender<>();
    logEvents.start();
    probeLogger.addAppender(logEvents);
  }

  @AfterEach
  void tearDown() {
    probeLogger.detachAppender(logEvents);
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

  @Test
  void probeInstanceHealth_upAndDown() {
    assertThat(RabbitmqProbe.probeInstanceHealth(INSTANCE_HANDLE, h -> admin).up()).isTrue();

    doThrow(new RuntimeException("connection refused")).when(admin).checkHealthy();
    InstanceHealth health = RabbitmqProbe.probeInstanceHealth(INSTANCE_HANDLE, h -> admin);
    assertThat(health.up()).isFalse();
    assertThat(health.detail()).contains("connection refused");

    List<ILoggingEvent> warns =
        logEvents.list.stream().filter(e -> e.getLevel() == Level.WARN).toList();
    assertThat(warns).hasSize(1);
    assertThat(warns.get(0).getFormattedMessage())
        .contains("instance probe failed")
        .contains(INSTANCE_NAME)
        .contains("connection refused");
    assertThat(warns.get(0).getThrowableProxy()).isNotNull();
  }

  @Test
  void probeInstanceHealth_badRequest_propagates() {
    assertThatThrownBy(
            () ->
                RabbitmqProbe.probeInstanceHealth(
                    INSTANCE_HANDLE,
                    h -> {
                      throw new BadRequestException(
                          SystemErrorCode.INVALID_ARGUMENT,
                          "rabbitmq instance registration data corrupted");
                    }))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("registration data corrupted");
  }

  @Test
  void probeHealth_upAndDown() {
    when(admin.vhostUp(VHOST)).thenReturn(true);
    ProbeResult.HealthProbe up = RabbitmqProbe.probeHealth(slotWithVhost(), s -> admin);
    assertThat(up.healthDetail()).isEqualTo("UP");

    when(admin.vhostUp(VHOST)).thenThrow(new RuntimeException("connection refused"));
    ProbeResult.HealthProbe down = RabbitmqProbe.probeHealth(slotWithVhost(), s -> admin);
    assertThat(down.healthDetail()).isEqualTo("DOWN");
  }

  @Test
  void probeStats_countsQueuesAndMessages() {
    QueueInfo q1 = new QueueInfo();
    q1.setName("q1");
    q1.setTotalMessages(7);
    QueueInfo q2 = new QueueInfo();
    q2.setName("q2");
    q2.setTotalMessages(3);
    when(admin.listQueueDetails(VHOST)).thenReturn(List.of(q1, q2));

    ProbeResult.StatsProbe stats = RabbitmqProbe.probeStats(slotWithVhost(), s -> admin);

    assertThat(stats.docCount()).isEqualTo(2);
    assertThat(stats.sizeBytes()).isEqualTo("10");
    assertThat(stats.extra()).containsEntry("vhost", VHOST);
  }

  @Test
  void probeLogs_emptyPage() {
    ShellRequest shell =
        new ShellRequest(
            SLOT_ID,
            VHOST,
            null,
            new ShellSpec(null, null, null, null, null, null),
            INSTANCE_HANDLE);
    ProbeResult.LogsProbe probe = RabbitmqProbe.probeLogs(shell, 0, 10, "q");
    assertThat(probe.slotId()).isEqualTo(SLOT_ID);
    assertThat(probe.total()).isZero();
    assertThat(probe.entries()).isEmpty();
  }

  @Test
  void probeStats_nullResourceName_throwsSystemException() {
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
    assertThatThrownBy(() -> RabbitmqProbe.probeStats(slot, s -> admin))
        .isInstanceOf(SystemException.class)
        .hasMessageContaining("no vhost name mapping");
  }
}
