/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.rabbitmq;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RabbitmqSpecTranslatorTest {

  @Test
  void shellParams_suffixValidated_vhostNameSource() {
    RabbitmqSlotSpec spec =
        new RabbitmqSlotSpec("it-vhost", new RabbitmqSeedSpec(List.of(), List.of(), List.of()));
    ShellSpec shell = RabbitmqSpecTranslator.toShellSpec(spec);
    assertThat(shell.suffix())
        .isEqualTo("it-vhost");
    assertThat(shell.createSchemaPrivilege()).isNull();
  }

  @Test
  void nullSuffix_passesThroughAsNull() {
    RabbitmqSlotSpec spec =
        new RabbitmqSlotSpec(null, new RabbitmqSeedSpec(List.of(), List.of(), List.of()));
    assertThat(RabbitmqSpecTranslator.toShellSpec(spec).suffix()).isNull();
  }

  @Test
  void illegalSuffix_rejectedBeforeTouchingShellSpec() {
    RabbitmqSlotSpec spec =
        new RabbitmqSlotSpec("BAD/VHOST", new RabbitmqSeedSpec(List.of(), List.of(), List.of()));
    assertThatThrownBy(() -> RabbitmqSpecTranslator.toShellSpec(spec))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("suffix");
  }

  @Test
  void seedPayload_carriesTopology() {
    var exchange = new RabbitmqSeedSpec.ExchangeDecl("ex", "topic", true, null);
    var queue = new RabbitmqSeedSpec.QueueDecl("q", true, false, false, null);
    var binding = new RabbitmqSeedSpec.BindingDecl("ex", "q", "rk", null);
    RabbitmqSlotSpec spec =
        new RabbitmqSlotSpec(
            null, new RabbitmqSeedSpec(List.of(exchange), List.of(queue), List.of(binding)));
    RabbitmqSeedPayload payload = RabbitmqSpecTranslator.toSeedPayload(spec);
    assertThat(payload).isNotNull();
    assertThat(payload.exchanges()).containsExactly(exchange);
    assertThat(payload.queues()).containsExactly(queue);
    assertThat(payload.bindings()).containsExactly(binding);
  }

  @Test
  void seedPayload_emptyTopology_returnsNull() {
    RabbitmqSlotSpec spec =
        new RabbitmqSlotSpec(null, new RabbitmqSeedSpec(List.of(), List.of(), List.of()));
    assertThat(RabbitmqSpecTranslator.toSeedPayload(spec)).isNull();
  }
}
