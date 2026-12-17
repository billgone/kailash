/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.redis.common;

import com.wxcount.common.exception.InternalErrorException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AclRuleComposerTest {

  private static final List<String> PERIOD1_RULES =
      List.of(

          "-swapdb",
          "-move",
          "-migrate",
          "-copy",

          "-monitor",
          "-sync",
          "-psync",
          "-acl",

          "-config",
          "-debug",
          "-module",
          "-shutdown",
          "-slaveof",
          "-replicaof",
          "-function",

          "-flushdb",
          "-flushall",

          "-client|kill",
          "-client|pause",
          "-client|unpause",
          "-client|no-evict",
          "-client|no-touch");

  private static final List<String> SPEC_INCREMENT =
      List.of(
          "-select",
          "-flushdb",
          "-randomkey",
          "-pubsub",
          "-info",
          "-script|flush",
          "-script|kill",
          "-script|debug",
          "-function",
          "-fcall",
          "-fcall_ro");

  private static List<String> sharedPlusIncrement() {
    List<String> all = new ArrayList<>(PERIOD1_RULES);
    all.addAll(SPEC_INCREMENT);
    return all;
  }

  @Test
  void compose_redisDirect_equalsPeriod1RulesItemByItem() {
    assertThat(AclRuleComposer.compose("redis")).containsExactlyElementsOf(PERIOD1_RULES);
  }

  @Test
  void compose_redisDirect_keepsSelectAllowed() {
    assertThat(AclRuleComposer.compose("redis")).doesNotContain("-select");
  }

  @Test
  void compose_redisPinned_isSharedBasePlusIncrement() {
    assertThat(AclRuleComposer.compose("redis-pinned"))
        .containsExactlyInAnyOrderElementsOf(sharedPlusIncrement());
  }

  @Test
  void compose_redisNs_isSharedBasePlusIncrement() {
    assertThat(AclRuleComposer.compose("redis-ns"))
        .containsExactlyInAnyOrderElementsOf(sharedPlusIncrement());
  }

  @Test
  void compose_tSeriesCommandsOnlyDisabledOnProxy() {
    assertThat(AclRuleComposer.compose("redis-pinned"))
        .doesNotContain("-tfcall", "-tfcallasync", "-tfunction");
    assertThat(AclRuleComposer.compose("redis-ns"))
        .doesNotContain("-tfcall", "-tfcallasync", "-tfunction");
  }

  @Test
  void compose_unknownCategory_failFast() {
    assertThatThrownBy(() -> AclRuleComposer.compose("mysql"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("mysql");
  }

  @Test
  void compose_returnsImmutableList() {
    assertThatThrownBy(() -> AclRuleComposer.compose("redis-pinned").add("-evil"))
        .isInstanceOf(UnsupportedOperationException.class);
  }

  @Test
  void proxyDisabledCommands_equalsPinnedGlobalConstraint() {
    assertThat(AclRuleComposer.proxyDisabledCommands())
        .isEqualTo("RANDOMKEY,FCALL,FCALL_RO,TFCALL,TFCALLASYNC,FUNCTION,TFUNCTION");
  }

  @Test
  void slotPrefix_format() {
    assertThat(AclRuleComposer.slotPrefix("s1")).isEqualTo("1|s1|");
    assertThat(AclRuleComposer.slotPrefix("kg-ab12cd34")).isEqualTo("1|kg-ab12cd34|");
  }
}
