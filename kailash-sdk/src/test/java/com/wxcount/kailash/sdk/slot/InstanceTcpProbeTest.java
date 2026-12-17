/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.slot;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.dto.InstanceHealth;
import java.net.ServerSocket;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InstanceTcpProbeTest {

  @Test
  @DisplayName("probe: reachable port reports up")
  void upWhenPortReachable() throws Exception {
    try (ServerSocket server = new ServerSocket(0)) {
      InstanceHealth h =
          InstanceTcpProbe.probe(
              "jdbc:postgresql://localhost:" + server.getLocalPort() + "/kailash", 1000);
      assertTrue(h.up());
    }
  }

  @Test
  @DisplayName("probe: closed port reports down")
  void downWhenPortClosed() {
    InstanceHealth h = InstanceTcpProbe.probe("http://localhost:1", 500);
    assertFalse(h.up());
  }

  @Test
  @DisplayName("probe: non-numeric port throws IllegalArgumentException carrying endpoint text")
  void throwsWhenPortNotNumeric() {
    BadRequestException e =
        assertThrows(
            BadRequestException.class,
            () -> InstanceTcpProbe.probe("http://db.example:not-a-port", 500));

    assertTrue(e.getMessage().contains("http://db.example:not-a-port"));
    assertTrue(e.getMessage().contains("db.example:not-a-port"));
  }

  @Test
  @DisplayName("parseHostPort: redis userinfo / jdbc path / bare http forms all resolve host:port")
  void parsesAllEndpointForms() {

    assertEquals("db.example:6379", InstanceTcpProbe.parseHostPort("redis://:pw@db.example:6379"));
    assertEquals(
        "db.example:5432",
        InstanceTcpProbe.parseHostPort("jdbc:postgresql://db.example:5432/kailash"));
    assertEquals("db.example:9200", InstanceTcpProbe.parseHostPort("http://db.example:9200"));
  }

  @Test
  void throwsWhenEndpointHasNoPortSegment() {
    assertThatThrownBy(() -> InstanceTcpProbe.probe("localhost", 100))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("endpoint has no host:port to probe");
  }
}
