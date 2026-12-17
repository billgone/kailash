/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.rabbitmq;

import com.wxcount.kailash.plugin.rabbitmq.driver.RabbitmqSnapshot;
import com.wxcount.kailash.plugin.rabbitmq.driver.RabbitmqSnapshotCodec;
import com.wxcount.kailash.plugin.rabbitmq.driver.RabbitmqTopology.BindingDecl;
import com.wxcount.kailash.plugin.rabbitmq.driver.RabbitmqTopology.ExchangeDecl;
import com.wxcount.kailash.plugin.rabbitmq.driver.RabbitmqTopology.QueueDecl;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.core.JacksonException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RabbitmqSnapshotCodecTest {

  @Test
  void roundtrip_typical() {
    RabbitmqSnapshot snap =
        new RabbitmqSnapshot(
            "slot-1",
            "ut-rabbitmq",
            "kg_abcd1234",
            List.of(new ExchangeDecl("ex1", "topic", true, false, false, Map.of())),
            List.of(new QueueDecl("q1", true, false, false, Map.of())),
            List.of(new BindingDecl("ex1", "q1", "k.#", Map.of())));
    assertThat(RabbitmqSnapshotCodec.decode(RabbitmqSnapshotCodec.encode(snap))).isEqualTo(snap);
  }

  @Test
  void roundtrip_emptyLists() {
    RabbitmqSnapshot snap =
        new RabbitmqSnapshot(
            "slot-2", "ut-rabbitmq", "kg_empty000", List.of(), List.of(), List.of());
    RabbitmqSnapshot back = RabbitmqSnapshotCodec.decode(RabbitmqSnapshotCodec.encode(snap));
    assertThat(back).isEqualTo(snap);
    assertThat(back.exchanges()).isNotNull().isEmpty();
    assertThat(back.queues()).isNotNull().isEmpty();
    assertThat(back.bindings()).isNotNull().isEmpty();
  }

  @Test
  void roundtrip_declarationsWithAllOptionalFields() {
    RabbitmqSnapshot snap =
        new RabbitmqSnapshot(
            "slot-3",
            "ut-rabbitmq",
            "kg_1a2b3c4d",
            List.of(
                new ExchangeDecl("ex-dlx", "fanout", true, false, false, Map.of()),
                new ExchangeDecl(
                    "ex-alt",
                    "direct",
                    true,
                    true,
                    false,
                    Map.of("x-alternate-exchange", "ex-dlx")),
                new ExchangeDecl("ex-internal", "fanout", true, false, true, Map.of())),
            List.of(
                new QueueDecl("q-ttl", true, false, false, Map.of("x-message-ttl", 60000)),
                new QueueDecl("q-tmp", false, true, true, Map.of("x-max-length", 100))),
            List.of(
                new BindingDecl("ex-dlx", "q-ttl", "k.#", Map.of()),
                new BindingDecl("ex-tmp", "q-tmp", null, Map.of("x-match", "all"))));
    RabbitmqSnapshot back = RabbitmqSnapshotCodec.decode(RabbitmqSnapshotCodec.encode(snap));
    assertThat(back).isEqualTo(snap);
    assertThat(back.exchanges().get(1).autoDelete())
        .as("exchange auto_delete property bit round-trips")
        .isTrue();
    assertThat(back.exchanges().get(2).internal())
        .as("exchange internal property bit round-trips")
        .isTrue();
    assertThat(back.bindings().get(1).routingKey())
        .as("null routingKey stays normalized to empty string after roundtrip")
        .isEmpty();
  }

  @Test
  void decode_legacyPayloadExchangeWithoutPropertyBits_defaultsFalse() {
    String legacy =
        """
        {"slotId":"slot-legacy","instanceName":"ut-rabbitmq","vhost":"kg_legacy000",
         "exchanges":[{"name":"ex1","type":"topic","durable":true,"arguments":{}}],
         "queues":[{"name":"q1","durable":true,"exclusive":false,"autoDelete":false,"arguments":{}}],
         "bindings":[{"source":"ex1","destination":"q1","routingKey":"k.#","arguments":{}}]}
        """;
    RabbitmqSnapshot back =
        RabbitmqSnapshotCodec.decode(legacy.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    assertThat(back.exchanges())
        .containsExactly(new ExchangeDecl("ex1", "topic", true, false, false, Map.of()));
    assertThat(back.queues()).containsExactly(new QueueDecl("q1", true, false, false, Map.of()));
    assertThat(back.bindings()).containsExactly(new BindingDecl("ex1", "q1", "k.#", Map.of()));
  }

  @Test
  void decode_garbagePayload_failFast() {

    assertThatThrownBy(() -> RabbitmqSnapshotCodec.decode(new byte[] {1, 2, 3}))
        .isInstanceOf(JacksonException.class);
  }
}
