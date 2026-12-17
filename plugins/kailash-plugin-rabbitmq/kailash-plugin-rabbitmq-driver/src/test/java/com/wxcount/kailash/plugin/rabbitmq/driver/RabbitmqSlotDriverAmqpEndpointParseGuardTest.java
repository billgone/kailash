/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.rabbitmq.driver;

import com.wxcount.common.exception.BadRequestException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RabbitmqSlotDriverAmqpEndpointParseGuardTest {

  @Test
  @DisplayName("happy path: amqp://host:port → AmqpEndpoint(host, port)")
  void happyPath() {
    RabbitmqSlotDriver.AmqpEndpoint endpoint =
        RabbitmqSlotDriver.AmqpEndpoint.parse("amqp://ut:5672");

    assertThat(endpoint.host()).isEqualTo("ut");
    assertThat(endpoint.port()).isEqualTo(5672);
  }

  @Test
  @DisplayName("非 URL → 400")
  void malformedUrl_rejected() {
    assertThatThrownBy(() -> RabbitmqSlotDriver.AmqpEndpoint.parse("::::not-a-uri"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("invalid rabbitmq instance endpoint");
  }

  @Test
  @DisplayName("scheme 非 amqp → 400")
  void nonAmqpScheme_rejected() {
    assertThatThrownBy(() -> RabbitmqSlotDriver.AmqpEndpoint.parse("http://ut:5672"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("scheme must be amqp");
  }

  @Test
  @DisplayName("缺 host → 400")
  void missingHost_rejected() {
    assertThatThrownBy(() -> RabbitmqSlotDriver.AmqpEndpoint.parse("amqp:///5672"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("missing host");
  }

  @Test
  @DisplayName("缺端口 → 400")
  void missingPort_rejected() {
    assertThatThrownBy(() -> RabbitmqSlotDriver.AmqpEndpoint.parse("amqp://ut"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("missing port");
  }
}
