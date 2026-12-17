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

class CommandDecisionTest {

  private final ObjectMapper mapper = new ObjectMapper();

  @Test
  @DisplayName("passThrough: action=PASS_THROUGH, all payloads empty")
  void passThrough() {
    CommandDecision decision = CommandDecision.passThrough();
    assertThat(decision.action()).isEqualTo(CommandDecision.Action.PASS_THROUGH);
    assertThat(decision.rewrittenParams()).isNull();
    assertThat(decision.synthesizedResult()).isNull();
    assertThat(decision.errorMessage()).isNull();
  }

  @Test
  @DisplayName("passWithRewrite: action=PASS_WITH_REWRITE, carries the deep-copied new params")
  void passWithRewrite_actionAndPayload() {
    ObjectNode params = mapper.createObjectNode().put("browserContextId", "ctx-1");
    CommandDecision decision = CommandDecision.passWithRewrite(params);
    assertThat(decision.action()).isEqualTo(CommandDecision.Action.PASS_WITH_REWRITE);
    assertThat(decision.rewrittenParams()).isNotSameAs(params);
    assertThat(decision.rewrittenParams().path("browserContextId").asString()).isEqualTo("ctx-1");
    assertThat(decision.synthesizedResult()).isNull();
    assertThat(decision.errorMessage()).isNull();
  }

  @Test
  @DisplayName(
      "passWithRewrite deep-copy independence: mutating the original params after decision"
          + " construction does not affect the decision payload")
  void passWithRewrite_deepCopyIndependence() {
    ObjectNode params = mapper.createObjectNode().put("browserContextId", "ctx-1");
    CommandDecision decision = CommandDecision.passWithRewrite(params);

    params.put("browserContextId", "MUTATED");
    params.put("extra", "leak");
    assertThat(decision.rewrittenParams().path("browserContextId").asString()).isEqualTo("ctx-1");
    assertThat(decision.rewrittenParams().has("extra")).isFalse();
  }

  @Test
  @DisplayName(
      "synthesize: action=SYNTHESIZE, carries the synthesized result (relay adds id before sending)")
  void synthesize() {
    ObjectNode result = mapper.createObjectNode().put("browserContextId", "ctx-1");
    CommandDecision decision = CommandDecision.synthesize(result);
    assertThat(decision.action()).isEqualTo(CommandDecision.Action.SYNTHESIZE);
    assertThat(decision.synthesizedResult()).isSameAs(result);
    assertThat(decision.rewrittenParams()).isNull();
    assertThat(decision.errorMessage()).isNull();
  }

  @Test
  @DisplayName("reject: action=REJECT, carries the error message (synthesized chrome-style error)")
  void reject() {
    CommandDecision decision = CommandDecision.reject("browserContextId does not match the slot");
    assertThat(decision.action()).isEqualTo(CommandDecision.Action.REJECT);
    assertThat(decision.errorMessage()).isEqualTo("browserContextId does not match the slot");
    assertThat(decision.rewrittenParams()).isNull();
    assertThat(decision.synthesizedResult()).isNull();
  }
}
