/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SecretDtoToStringTest {

  private static final String SECRET = "s3cr3t-Passw0rd!";

  @Test
  @DisplayName("LoginRequest.toString 不含密码明文（username 保留可诊断）")
  void loginRequestMasksPassword() {
    String text = new LoginRequest("root", SECRET).toString();
    assertFalse(text.contains(SECRET), "LoginRequest.toString 泄漏密码: " + text);
    assertTrue(text.contains("***"), "应打 *** 占位: " + text);
    assertTrue(text.contains("root"), "username 应保留可诊断: " + text);
  }

  @Test
  @DisplayName("CreateUserRequest.toString 不含密码明文")
  void createUserRequestMasksPassword() {
    String text =
        new CreateUserRequest("alice", "Alice", SECRET, "TENANT_USER", "t1", "pool1").toString();
    assertFalse(text.contains(SECRET), "CreateUserRequest.toString 泄漏密码: " + text);
    assertTrue(text.contains("***"), "应打 *** 占位: " + text);
    assertTrue(text.contains("alice"), "username 应保留可诊断: " + text);
  }

  @Test
  @DisplayName("ChangePasswordRequest.toString 不含新密码明文")
  void changePasswordRequestMasksPassword() {
    String text = new ChangePasswordRequest(SECRET).toString();
    assertFalse(text.contains(SECRET), "ChangePasswordRequest.toString 泄漏密码: " + text);
    assertTrue(text.contains("***"), "应打 *** 占位: " + text);
  }

  @Test
  @DisplayName("ChangeOwnPasswordRequest.toString 不含旧/新密码明文")
  void changeOwnPasswordRequestMasksPasswords() {
    String text = new ChangeOwnPasswordRequest("old-" + SECRET, "new-" + SECRET).toString();
    assertFalse(text.contains(SECRET), "ChangeOwnPasswordRequest.toString 泄漏密码: " + text);
    assertTrue(text.contains("***"), "应打 *** 占位: " + text);
  }

  @Test
  @DisplayName("LoginResult.toString 不含 token 明文（响应体同样进 DEBUG 日志）")
  void loginResultMasksToken() {
    String text =
        new LoginResult("jwt-" + SECRET, java.time.Instant.parse("2026-11-22T00:00:00Z"))
            .toString();
    assertFalse(text.contains(SECRET), "LoginResult.toString 泄漏 token: " + text);
    assertTrue(text.contains("***"), "应打 *** 占位: " + text);
  }

  @Test
  @DisplayName("null 安全：secret 字段为 null 时不抛（打 null 而非 ***）")
  void nullSecretsDoNotThrow() {
    assertTrue(new LoginRequest(null, null).toString().contains("null"));
    assertTrue(new ChangePasswordRequest(null).toString().contains("null"));
    assertTrue(new LoginResult(null, null).toString().contains("null"));

    assertTrue(new ChangeOwnPasswordRequest(null, null).toString().contains("null"));
    assertTrue(
        new CreateUserRequest(null, null, null, null, null, null).toString().contains("null"));
  }

  @Test
  @DisplayName("Slot.toString 不泄漏带密 URL 里的密码（userinfo 与 query 两种形式都脱敏）")
  void slotToStringMasksAuthUrls() {
    java.util.Map<String, String> urls = new java.util.LinkedHashMap<>();
    urls.put("jdbc", "jdbc:postgresql://h:5432/db?options=-c%20search_path%3Dkg%2Cpublic");
    urls.put("jdbcAuth", "jdbc:postgresql://h:5432/db?user=ku&password=" + SECRET);
    urls.put("libpq", "postgresql://h:5432/db?options=o");
    urls.put("libpqAuth", "postgresql://ku:" + SECRET + "@h:5432/db");
    String text =
        new Slot(
                "s1",
                "postgresql",
                "kg_x",
                new SdkTestConnection("postgresql", "h", 5432, "db"),
                urls,
                new SlotCredentials("ku", SECRET, null),
                SlotStatus.PROVISIONED,
                null,
                null,
                null,
                null,
                null)
            .toString();
    assertFalse(text.contains(SECRET), "Slot.toString 泄漏密码: " + text);

    assertTrue(text.contains("libpqAuth=postgresql://***@h:5432/db"), text);
    assertTrue(text.contains("user=***&password=***"), text);
    assertTrue(
        text.contains("jdbc=jdbc:postgresql://h:5432/db?options=-c%20search_path%3Dkg%2Cpublic"));

    assertTrue(text.contains("credentials=SlotCredentials(username=***, password=***"));
  }

  @Test
  @DisplayName("SlotView.toString 同款脱敏（与 Slot 共用 ConnectionUrls.maskAuthUrls 一处规则）")
  void slotViewToStringMasksAuthUrls() {
    java.util.Map<String, String> urls = new java.util.LinkedHashMap<>();
    urls.put("redis", "redis://h:6379/3");
    urls.put("redisAuth", "redis://" + SECRET + ":pw@h:6379/3");
    urls.put("jdbcAuth", "jdbc:postgresql://h:5432/db?user=" + SECRET + "&password=pw");
    String text =
        new SlotView(
                "s1",
                "redis",
                "3",
                null,
                urls,
                null,
                SlotStatus.PROVISIONED,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                java.time.Instant.parse("2026-09-01T00:00:00Z"))
            .toString();
    assertFalse(text.contains(SECRET), "SlotView.toString 泄漏密码: " + text);
    assertTrue(text.contains("redisAuth=redis://***@h:6379/3"), text);
    assertTrue(text.contains("jdbcAuth=jdbc:postgresql://h:5432/db?user=***&password=***"), text);
    assertTrue(text.contains("redis=redis://h:6379/3"), text);
  }
}
