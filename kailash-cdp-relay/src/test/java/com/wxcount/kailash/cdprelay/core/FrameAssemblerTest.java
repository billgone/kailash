/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.core;

import com.wxcount.common.exception.InternalErrorException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FrameAssemblerTest {

  @Test
  @DisplayName(
      "single fragment complete frame: complete() parses correct JSON after feed(data, true)")
  void singleFragment_completeFrame() {
    FrameAssembler assembler = new FrameAssembler(1024);
    assembler.feed("{\"id\":1,\"method\":\"Target.createTarget\"}", true);
    assertThat(assembler.isOverflow()).isFalse();

    JsonNode frame = assembler.complete();
    assertThat(frame.path("id").asLong()).isEqualTo(1L);
    assertThat(frame.path("method").asString()).isEqualTo("Target.createTarget");
  }

  @Test
  @DisplayName(
      "multi-fragment assembly: fragments with last=false concatenated; complete() before"
          + " all fragments fail-fast")
  void multipleFragments_assembled() {
    FrameAssembler assembler = new FrameAssembler(1024);
    assembler.feed("{\"id\":7,", false);

    assertThatThrownBy(assembler::complete).isInstanceOf(InternalErrorException.class);
    assembler.feed("\"method\":\"Runtime.evaluate\",", false);
    assembler.feed("\"params\":{\"expression\":\"1+1\"}}", true);

    JsonNode frame = assembler.complete();
    assertThat(frame.path("id").asLong()).isEqualTo(7L);
    assertThat(frame.path("method").asString()).isEqualTo("Runtime.evaluate");
    assertThat(frame.path("params").path("expression").asString()).isEqualTo("1+1");
  }

  @Test
  @DisplayName(
      "frame overflow: exceeding maxFrameBytes mid-assembly → isOverflow, later fragments"
          + " dropped without throwing, complete() throws ISE")
  void overflow_flaggedAndToleratesFurtherFragments() {
    FrameAssembler assembler = new FrameAssembler(16);
    assembler.feed("{\"id\":1,\"method\":", false);
    assertThat(assembler.isOverflow()).isTrue();

    assembler.feed("\"Page.navigate\"}", true);
    assertThat(assembler.isOverflow()).isTrue();

    assertThatThrownBy(assembler::complete).isInstanceOf(InternalErrorException.class);
  }

  @Test
  @DisplayName(
      "limit boundary: total exactly equal to maxFrameBytes is not overflow (strictly"
          + " greater triggers)")
  void exactLimit_notOverflow() {
    FrameAssembler assembler = new FrameAssembler(10);
    assembler.feed("1234567890", true);
    assertThat(assembler.isOverflow()).isFalse();
    assertThat(assembler.complete().asString()).isEqualTo("1234567890");
  }

  @Test
  @DisplayName(
      "reset after complete(): taking a frame while unfinished fail-fast, next frame"
          + " assembly continues seamlessly")
  void resetAfterComplete() {
    FrameAssembler assembler = new FrameAssembler(1024);
    assembler.feed("{\"id\":1}", true);
    assembler.complete();

    assertThatThrownBy(assembler::complete).isInstanceOf(InternalErrorException.class);
    assertThat(assembler.isOverflow()).isFalse();

    assembler.feed("{\"method\":\"Target.targetCrashed\"", false);
    assembler.feed("}", true);
    assertThat(assembler.complete().path("method").asString()).isEqualTo("Target.targetCrashed");
  }

  @Test
  @DisplayName(
      "complete() before finished → IllegalStateException (fail-fast, no half-built"
          + " frame returned)")
  void completeBeforeFinished_failsFast() {
    FrameAssembler assembler = new FrameAssembler(1024);
    assembler.feed("{\"id\":1", false);
    assertThatThrownBy(assembler::complete).isInstanceOf(InternalErrorException.class);
  }

  @Test
  @DisplayName(
      "malformed JSON: complete() throws JacksonException (caller closes with 1007) and"
          + " state resets")
  void malformedJson_throwsAndResets() {
    FrameAssembler assembler = new FrameAssembler(1024);
    assembler.feed("{\"id\":1,}", true);
    assertThatThrownBy(assembler::complete).isInstanceOf(JacksonException.class);

    assertThatThrownBy(assembler::complete).isInstanceOf(InternalErrorException.class);
    assembler.feed("{\"id\":2}", true);
    assertThat(assembler.complete().path("id").asLong()).isEqualTo(2L);
  }
}
