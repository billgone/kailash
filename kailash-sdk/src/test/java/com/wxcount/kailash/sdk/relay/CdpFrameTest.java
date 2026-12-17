/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.relay;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;

class CdpFrameTest {

  private final ObjectMapper mapper = new ObjectMapper();

  @Test
  @DisplayName("command frame: has id → isCommand=true / isEvent=false")
  void commandFrame_hasId() {
    CdpFrame frame =
        new CdpFrame(
            mapper.readTree(
                "{\"id\":7,\"method\":\"Target.createTarget\",\"params\":{\"url\":\"about:blank\"}}"));
    assertThat(frame.isCommand()).isTrue();
    assertThat(frame.isEvent()).isFalse();
  }

  @Test
  @DisplayName("event frame: no id → isCommand=false / isEvent=true")
  void eventFrame_noId() {
    CdpFrame frame =
        new CdpFrame(
            mapper.readTree(
                "{\"method\":\"Target.targetCreated\",\"params\":{\"targetInfo\":{\"targetId\":\"t1\"}}}"));
    assertThat(frame.isCommand()).isFalse();
    assertThat(frame.isEvent()).isTrue();
  }

  @Test
  @DisplayName("id: extracts the command frame id field")
  void id_extracts() {
    CdpFrame frame = new CdpFrame(mapper.readTree("{\"id\":42,\"method\":\"Runtime.evaluate\"}"));
    assertThat(frame.id()).isEqualTo(42L);
  }

  @Test
  @DisplayName("method: extracts the method name; missing → null")
  void method_presentAndMissing() {
    assertThat(new CdpFrame(mapper.readTree("{\"id\":1,\"method\":\"Runtime.evaluate\"}")).method())
        .isEqualTo("Runtime.evaluate");
    assertThat(new CdpFrame(mapper.readTree("{\"id\":1,\"result\":{}}")).method()).isNull();
  }

  @Test
  @DisplayName("params: present → returns the params node; missing → MissingNode (not null)")
  void params_presentAndMissing() {
    JsonNode params =
        new CdpFrame(
                mapper.readTree(
                    "{\"id\":1,\"method\":\"Page.navigate\",\"params\":{\"url\":\"https://x\"}}"))
            .params();
    assertThat(params.isObject()).isTrue();
    assertThat(params.path("url").asString()).isEqualTo("https://x");

    JsonNode missing =
        new CdpFrame(mapper.readTree("{\"method\":\"Runtime.executionContextCreated\"}")).params();
    assertThat(missing.isMissingNode()).isTrue();
  }

  @Test
  @DisplayName("sessionId: flat mode extracts the command's session; missing → null")
  void sessionId_presentAndMissing() {
    assertThat(
            new CdpFrame(
                    mapper.readTree(
                        "{\"id\":2,\"method\":\"Runtime.runIfWaitingForDebugger\",\"sessionId\":\"S1\"}"))
                .sessionId())
        .isEqualTo("S1");
    assertThat(
            new CdpFrame(mapper.readTree("{\"id\":2,\"method\":\"Runtime.evaluate\"}")).sessionId())
        .isNull();
  }

  @Test
  @DisplayName("raw: thin wrapper never rewrites — returns the same node given at construction")
  void raw_sameInstance() {
    JsonNode node = mapper.readTree("{\"id\":9,\"method\":\"Browser.getVersion\"}");
    assertThat(new CdpFrame(node).raw()).isSameAs(node);
  }
}
