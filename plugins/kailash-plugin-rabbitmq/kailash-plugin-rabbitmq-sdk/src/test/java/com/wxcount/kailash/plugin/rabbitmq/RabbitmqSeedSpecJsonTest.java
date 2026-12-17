/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.rabbitmq;

import com.wxcount.common.exception.BadRequestException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RabbitmqSeedSpecJsonTest {

  private final ObjectMapper mapper =
      new ObjectMapper()
          .rebuild()
          .registerSubtypes(RabbitmqSlotSpec.class, RabbitmqSeedSpec.class)
          .build();

  @Test
  void nullLists_normalizedToEmptyAndIsEmpty() {
    RabbitmqSeedSpec seed = new RabbitmqSeedSpec(null, null, null);
    assertTrue(seed.exchanges().isEmpty());
    assertTrue(seed.queues().isEmpty());
    assertTrue(seed.bindings().isEmpty());
    assertTrue(seed.isEmpty());
    assertEquals("rabbitmq", seed.category());
    assertEquals(0, seed.seedEntryCount());
  }

  @Test
  void entryCount_sumsAllThreeDeclarationLists() {
    RabbitmqSeedSpec seed =
        new RabbitmqSeedSpec(
            List.of(
                new RabbitmqSeedSpec.ExchangeDecl("ex1", "direct", true, null),
                new RabbitmqSeedSpec.ExchangeDecl("ex2", "topic", true, null)),
            List.of(new RabbitmqSeedSpec.QueueDecl("q", true, false, false, null)),
            List.of(
                new RabbitmqSeedSpec.BindingDecl("ex1", "q", "a", null),
                new RabbitmqSeedSpec.BindingDecl("ex2", "q", "b", null),
                new RabbitmqSeedSpec.BindingDecl("ex2", "q", "c", null)));
    assertEquals(6, seed.seedEntryCount());
  }

  @Test
  void declNullArgumentsAndRoutingKey_normalized() {
    RabbitmqSeedSpec.ExchangeDecl exchange =
        new RabbitmqSeedSpec.ExchangeDecl("ex", "topic", true, null);
    RabbitmqSeedSpec.QueueDecl queue =
        new RabbitmqSeedSpec.QueueDecl("q", true, false, false, null);
    RabbitmqSeedSpec.BindingDecl binding = new RabbitmqSeedSpec.BindingDecl("ex", "q", null, null);
    assertEquals(Map.of(), exchange.arguments());
    assertEquals(Map.of(), queue.arguments());
    assertEquals("", binding.routingKey());
    assertEquals(Map.of(), binding.arguments());
  }

  @Test
  void roundTrip_preservesArguments() throws Exception {
    RabbitmqSeedSpec original =
        new RabbitmqSeedSpec(
            List.of(new RabbitmqSeedSpec.ExchangeDecl("ex", "headers", true, Map.of("x-alt", "1"))),
            List.of(
                new RabbitmqSeedSpec.QueueDecl(
                    "q", true, false, false, Map.of("x-max-length", 100))),
            List.of(new RabbitmqSeedSpec.BindingDecl("ex", "q", "k.*", Map.of("x-match", "all"))));

    String json = mapper.writeValueAsString(original);
    RabbitmqSeedSpec restored = mapper.readValue(json, RabbitmqSeedSpec.class);

    assertEquals(Map.of("x-alt", "1"), restored.exchanges().get(0).arguments());
    assertEquals(Map.of("x-max-length", 100), restored.queues().get(0).arguments());
    assertEquals(Map.of("x-match", "all"), restored.bindings().get(0).arguments());
    assertEquals("k.*", restored.bindings().get(0).routingKey());
  }

  @Test
  void nullArgumentValue_rejectedWithClearMessage() {

    Map<String, Object> withNull = new HashMap<>();
    withNull.put("x-max-length", null);

    BadRequestException ex =
        assertThrows(
            BadRequestException.class,
            () -> new RabbitmqSeedSpec.QueueDecl("q", true, false, false, withNull));
    assertTrue(
        ex.getMessage().contains("arguments must not contain null values: key=x-max-length"),
        "actual message: " + ex.getMessage());
  }

  @Test
  void deserializeNullArgumentValue_rejectedWithClearMessage() {

    String json =
        "{\"category\":\"rabbitmq\",\"queues\":[{\"name\":\"q\",\"durable\":true,\"exclusive\":false,"
            + "\"autoDelete\":false,\"arguments\":{\"x-max-length\":null}}]}";

    Exception ex =
        assertThrows(Exception.class, () -> mapper.readValue(json, RabbitmqSeedSpec.class));
    Throwable root = ex;
    while (root.getCause() != null) {
      root = root.getCause();
    }
    assertTrue(
        root instanceof BadRequestException
            && root.getMessage()
                .contains("arguments must not contain null values: key=x-max-length"),
        "expected root cause BadRequestException with key-named message, got: " + ex);
  }
}
