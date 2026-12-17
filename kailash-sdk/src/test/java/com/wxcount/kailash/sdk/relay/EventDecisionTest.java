/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.relay;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import static org.assertj.core.api.Assertions.assertThat;

class EventDecisionTest {

  private final ObjectMapper mapper = new ObjectMapper();

  @Test
  @DisplayName("forward: action=FORWARD, no rewrite payload")
  void forward() {
    EventDecision decision = EventDecision.forward();
    assertThat(decision.action()).isEqualTo(EventDecision.Action.FORWARD);
    assertThat(decision.rewrittenParams()).isNull();
  }

  @Test
  @DisplayName("drop: action=DROP, no rewrite payload")
  void drop() {
    EventDecision decision = EventDecision.drop();
    assertThat(decision.action()).isEqualTo(EventDecision.Action.DROP);
    assertThat(decision.rewrittenParams()).isNull();
  }

  @Test
  @DisplayName(
      "forwardWithRewrite deep-copy independence: mutating the original params after decision"
          + " construction does not affect the decision payload")
  void forwardWithRewrite_deepCopyIndependence() {
    ObjectNode params = mapper.createObjectNode();
    params.set("targetInfo", mapper.createObjectNode().put("targetId", "t1"));
    EventDecision decision = EventDecision.forwardWithRewrite(params);
    assertThat(decision.action()).isEqualTo(EventDecision.Action.FORWARD_WITH_REWRITE);
    assertThat(decision.rewrittenParams()).isNotSameAs(params);

    params.set("targetInfo", mapper.createObjectNode().put("targetId", "MUTATED"));
    assertThat(decision.rewrittenParams().path("targetInfo").path("targetId").asString())
        .isEqualTo("t1");
  }
}
