/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.rabbitmq;

import com.wxcount.kailash.sdk.dto.SlotSpec;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RabbitmqSlotSpecJsonTest {

  private final ObjectMapper mapper =
      new ObjectMapper()
          .rebuild()
          .registerSubtypes(RabbitmqSlotSpec.class, RabbitmqSeedSpec.class)
          .build();

  @Test
  void deserialize_vhostNameAndNestedSeed_seedWithoutCategory_form() throws Exception {
    String json =
        """
        {
          "category":"rabbitmq",
          "vhostName":"it_shared",
          "seed":{
            "exchanges":[{"name":"ex1","type":"topic","durable":true}],
            "queues":[{"name":"q1","durable":true,"exclusive":false,"autoDelete":false}],
            "bindings":[{"source":"ex1","destination":"q1","routingKey":"k.#"}]
          }
        }
        """;
    SlotSpec spec = mapper.readValue(json, SlotSpec.class);
    assertInstanceOf(RabbitmqSlotSpec.class, spec);
    RabbitmqSlotSpec rabbit = (RabbitmqSlotSpec) spec;
    assertEquals("it_shared", rabbit.vhostName());
    assertNotNull(rabbit.seed());
    assertEquals(1, rabbit.seed().exchanges().size());
    assertEquals("ex1", rabbit.seed().exchanges().get(0).name());
    assertEquals("topic", rabbit.seed().exchanges().get(0).type());
    assertTrue(rabbit.seed().exchanges().get(0).durable());
    assertEquals(1, rabbit.seed().queues().size());
    assertEquals("q1", rabbit.seed().queues().get(0).name());
    assertEquals(1, rabbit.seed().bindings().size());
    assertEquals("ex1", rabbit.seed().bindings().get(0).source());
    assertEquals("q1", rabbit.seed().bindings().get(0).destination());
    assertEquals("k.#", rabbit.seed().bindings().get(0).routingKey());
  }

  @Test
  void deserialize_nestedSeed_withCategory_form() throws Exception {

    String json =
        """
        {
          "category":"rabbitmq",
          "seed":{"category":"rabbitmq","queues":[{"name":"q1","durable":true,"exclusive":false,"autoDelete":false}]}
        }
        """;
    RabbitmqSlotSpec rabbit = (RabbitmqSlotSpec) mapper.readValue(json, SlotSpec.class);
    assertNotNull(rabbit.seed());
    assertEquals(1, rabbit.seed().queues().size());
  }

  @Test
  void deserialize_nullVhostName_nullSeedDefaults() throws Exception {
    String json =
        """
        {"category":"rabbitmq"}
        """;
    RabbitmqSlotSpec rabbit = (RabbitmqSlotSpec) mapper.readValue(json, SlotSpec.class);
    assertNull(rabbit.vhostName());
    assertNotNull(rabbit.seed());
    assertTrue(rabbit.seed().isEmpty());
  }

  @Test
  void serialize_roundTripPreservesVhostNameAndSeed() throws Exception {
    RabbitmqSeedSpec seed =
        new RabbitmqSeedSpec(
            List.of(new RabbitmqSeedSpec.ExchangeDecl("ex1", "direct", true, null)),
            List.of(new RabbitmqSeedSpec.QueueDecl("q1", true, false, false, null)),
            List.of(new RabbitmqSeedSpec.BindingDecl("ex1", "q1", "rk", null)));
    RabbitmqSlotSpec original = new RabbitmqSlotSpec("it_x", seed);

    String json = mapper.writeValueAsString(original);
    RabbitmqSlotSpec restored = (RabbitmqSlotSpec) mapper.readValue(json, SlotSpec.class);

    assertEquals("it_x", restored.vhostName());
    assertEquals(1, restored.seed().exchanges().size());
    assertEquals("ex1", restored.seed().exchanges().get(0).name());
    assertEquals("direct", restored.seed().exchanges().get(0).type());
    assertEquals(1, restored.seed().bindings().size());
    assertEquals("rk", restored.seed().bindings().get(0).routingKey());
  }

  @Test
  void resourceName_pendingPlaceholder() {
    RabbitmqSlotSpec spec = new RabbitmqSlotSpec(null, null);
    assertEquals("rabbitmq-pending-slot-1", spec.resourceName("slot-1"));
    assertEquals("rabbitmq", spec.category());
  }
}
