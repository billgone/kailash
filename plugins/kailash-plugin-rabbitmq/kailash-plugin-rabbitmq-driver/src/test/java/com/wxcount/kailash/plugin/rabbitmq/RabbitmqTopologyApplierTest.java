/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.rabbitmq;

import com.wxcount.kailash.plugin.rabbitmq.RabbitmqSeedSpec.BindingDecl;
import com.wxcount.kailash.plugin.rabbitmq.RabbitmqSeedSpec.ExchangeDecl;
import com.wxcount.kailash.plugin.rabbitmq.RabbitmqSeedSpec.QueueDecl;
import com.wxcount.kailash.plugin.rabbitmq.driver.RabbitmqTopology;
import com.wxcount.kailash.plugin.rabbitmq.driver.RabbitmqTopologyApplier;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RabbitmqTopologyApplierTest {

  @Test
  void topologyOf_mapsSeed_exchangeAutoDeleteAndInternalAlwaysFalse() {
    RabbitmqSeedPayload seed =
        new RabbitmqSeedPayload(
            List.of(new ExchangeDecl("ex1", "topic", true, Map.of("alternate-exchange", "ex2"))),
            List.of(new QueueDecl("q1", true, false, false, Map.of("x-message-ttl", 1000))),
            List.of(new BindingDecl("ex1", "q1", "k.#", Map.of())));

    RabbitmqTopology topology = RabbitmqTopologyApplier.topologyOf(seed);

    assertThat(topology.exchanges())
        .containsExactly(
            new RabbitmqTopology.ExchangeDecl(
                "ex1", "topic", true, false, false, Map.of("alternate-exchange", "ex2")));
    assertThat(topology.queues())
        .containsExactly(
            new RabbitmqTopology.QueueDecl(
                "q1", true, false, false, Map.of("x-message-ttl", 1000)));
    assertThat(topology.bindings())
        .containsExactly(new RabbitmqTopology.BindingDecl("ex1", "q1", "k.#", Map.of()));
  }
}
