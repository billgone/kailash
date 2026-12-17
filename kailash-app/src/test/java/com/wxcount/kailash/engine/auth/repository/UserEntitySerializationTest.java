/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.repository;

import com.wxcount.kailash.engine.config.KailashMetaJson;
import com.wxcount.kailash.sdk.auth.UserRole;
import java.time.Instant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

class UserEntitySerializationTest {

  @BeforeAll
  static void installMapper() {

    KailashMetaJson.install(JsonMapper.builder().build());
  }

  @Test
  void serialize_entity_omitsPasswordHash() {
    UserEntity user = new UserEntity();
    user.setId("u-1");
    user.setUsername("zhangsan");
    user.setNickName("Zhang San");
    user.setPasswordHash("$2a$10$test-only-fake-bcrypt-hash");
    user.setRole(UserRole.USER);
    user.setCreatedAt(Instant.parse("2026-01-01T00:00:00Z"));
    user.setUpdatedAt(Instant.parse("2026-01-01T00:00:00Z"));

    JsonNode json = KailashMetaJson.mapper().valueToTree(user);

    assertThat(json.has("passwordHash"))
        .as("BCrypt hash must not appear in the serialization output")
        .isFalse();
    assertThat(json.has("username"))
        .as(
            "other fields still serialize normally (guards against a false green from serialization being broken wholesale)")
        .isTrue();
  }
}
