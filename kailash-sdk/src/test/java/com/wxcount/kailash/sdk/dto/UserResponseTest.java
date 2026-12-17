/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class UserResponseTest {

  private final ObjectMapper mapper = new ObjectMapper();

  @Test
  void recordComponents() {
    Instant created = Instant.parse("2026-09-02T08:00:00Z");
    UserResponse resp = new UserResponse("u1", "root", "Root Admin", "ROOT", null, null, created);
    assertEquals("u1", resp.id());
    assertEquals("root", resp.username());
    assertEquals("Root Admin", resp.nickName());
    assertEquals("ROOT", resp.role());
    assertNull(resp.tenantId(), "ROOT is platform level, tenantId is null");
    assertNull(resp.agentPool());
    assertEquals(created, resp.createdAt());
  }

  @Test
  void serializationRoundTrip() throws Exception {
    Instant created = Instant.parse("2026-09-02T08:00:00Z");
    UserResponse original =
        new UserResponse("u2", "alice", "Alice", "USER", "tenant-a", null, created);
    String json = mapper.writeValueAsString(original);
    UserResponse back = mapper.readValue(json, UserResponse.class);
    assertEquals(original.id(), back.id());
    assertEquals(original.username(), back.username());
    assertEquals(original.nickName(), back.nickName());
    assertEquals(original.role(), back.role());
    assertEquals(original.tenantId(), back.tenantId());
    assertEquals(original.agentPool(), back.agentPool());
    assertEquals(original.createdAt(), back.createdAt());
  }

  @Test
  void equality_sameValues() {
    Instant created = Instant.parse("2026-09-02T08:00:00Z");
    UserResponse a = new UserResponse("u1", "root", "Root", "ROOT", null, null, created);
    UserResponse b = new UserResponse("u1", "root", "Root", "ROOT", null, null, created);
    assertEquals(a, b);
    assertEquals(a.hashCode(), b.hashCode());
  }
}
