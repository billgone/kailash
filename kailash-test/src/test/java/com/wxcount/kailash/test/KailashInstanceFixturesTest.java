/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.test;

import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import com.wxcount.kailash.sdk.dto.InstanceRegistration;
import java.sql.Timestamp;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class KailashInstanceFixturesTest {

  @Test
  void register_insertsEmbeddedAgentRowWithCredentialBoundary() {
    JdbcTemplate jdbc = mock(JdbcTemplate.class);

    when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
    when(jdbc.queryForObject(
            anyString(),
            any(org.springframework.jdbc.core.RowMapper.class),
            eq("chrome"),
            eq("it-chrome")))
        .thenReturn(
            new InstanceDescriptor(
                "it-chrome",
                "chrome",
                null,
                "http://127.0.0.1:9222",
                null,
                true,
                0L,
                7,
                "agent-embedded",
                "tenant-default",
                null));

    InstanceDescriptor descriptor =
        KailashInstanceFixtures.register(
            jdbc, "chrome", "it-chrome", stubRegistration(), java.util.List.of());

    assertThat(descriptor.name()).isEqualTo("it-chrome");
    assertThat(descriptor.agentId()).isEqualTo("agent-embedded");

    verify(jdbc)
        .update(
            eq("DELETE FROM ka_instance WHERE category = ? AND name = ?"),
            eq("chrome"),
            eq("it-chrome"));

    verify(jdbc)
        .update(
            contains("INSERT INTO ka_instance"),
            eq("chrome"),
            eq("it-chrome"),
            eq("agent-embedded"),
            eq("tenant-default"),
            eq(null),
            eq("http://127.0.0.1:9222"),
            eq(null),
            any(Timestamp.class),
            eq(7),
            eq("[]"));
  }

  @Test
  void register_withoutCapacity_failsFastWithoutTouchingDb() {
    JdbcTemplate jdbc = mock(JdbcTemplate.class);
    InstanceRegistration noCapacity =
        new InstanceRegistration(null, "http://127.0.0.1:9222", null, null, null, Map.of());

    assertThatThrownBy(
            () ->
                KailashInstanceFixtures.register(
                    jdbc, "chrome", "it-chrome", noCapacity, java.util.List.of()))
        .isInstanceOf(AssertionError.class)
        .hasMessageContaining("capacity");
    verify(jdbc, never()).update(anyString(), any(Object[].class));
  }

  @Test
  void deregister_deletesRowWithoutActiveSlots() {
    JdbcTemplate jdbc = mock(JdbcTemplate.class);

    KailashInstanceFixtures.deregister(jdbc, "chrome", "it-chrome");

    verify(jdbc).update(contains("DELETE FROM ka_instance"), eq("chrome"), eq("it-chrome"));
  }

  private static InstanceRegistration stubRegistration() {
    return KailashInstanceFixtures.registration(null, "http://127.0.0.1:9222", null, 7);
  }
}
