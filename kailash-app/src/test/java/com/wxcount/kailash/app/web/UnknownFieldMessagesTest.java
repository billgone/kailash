/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.app.web;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UnknownFieldMessagesTest {

  @Test
  @DisplayName("overlong property is truncated to 200 chars + \"...\"")
  void overlongPropertyTruncated() {
    String longKey = "a".repeat(300);
    String message = UnknownFieldMessages.unknownField(longKey, List.of("timeoutSeconds"), "redis");
    assertTrue(
        message.contains("unknown field \"" + "a".repeat(200) + "...\""),
        "超长键须截断为 200 字符 + \"...\"：" + message);
    assertFalse(message.contains("a".repeat(201)), "截断点之后不得残留键名内容：" + message);

    String sanitized = UnknownFieldMessages.sanitizeProperty(longKey);
    assertEquals(203, sanitized.length(), "净化值 = 200 字符 + 3 字符 \"...\"");
    assertTrue(sanitized.endsWith("..."), "截断须带 \"...\" 后缀标明有省略");
  }

  @Test
  @DisplayName("property with newlines/control chars is stripped of control characters")
  void controlCharactersStripped() {
    String hostileKey = "idem\npotency\rKey\tX\u0000Y";
    String message = UnknownFieldMessages.unknownField(hostileKey, List.of("timeoutSeconds"), null);
    assertTrue(
        message.contains("unknown field \"idempotencyKeyXY\""),
        "换行/回车/制表/NUL 等控制字符须全剥、正文保留：" + message);
    assertFalse(message.contains("\n"), "消息不得含换行（防多行日志伪造）：" + message);
    assertFalse(message.contains("\r"), "消息不得含回车：" + message);
    assertFalse(message.contains("\t"), "消息不得含制表符：" + message);

    assertEquals(
        "idempotencyKeyXY", UnknownFieldMessages.sanitizeProperty(hostileKey), "净化值 = 去控制字符后的键名正文");
  }

  @Test
  @DisplayName("normal property passes through untouched")
  void normalPropertyUntouched() {
    assertEquals("idempotencyKey", UnknownFieldMessages.sanitizeProperty("idempotencyKey"));
    assertEquals(
        "unknown field \"idempotencyKey\" for category \"redis\" (valid fields: timeoutSeconds)",
        UnknownFieldMessages.unknownField("idempotencyKey", List.of("timeoutSeconds"), "redis"));
  }

  @Test
  @DisplayName(
      "sanitizeValue renders null, strips control characters and truncates like property names")
  void sanitizeValueSharesPropertySanitizing() {
    assertEquals("null", UnknownFieldMessages.sanitizeValue(null), "null 值渲染为字面量 null");
    assertEquals("0", UnknownFieldMessages.sanitizeValue(0), "非字符串值按 toString");

    String hostile = "01.2.3\n" + "x".repeat(300);
    String sanitized = UnknownFieldMessages.sanitizeValue(hostile);
    assertEquals("01.2.3" + "x".repeat(194) + "...", sanitized, "去换行后截断为 200 字符 + \"...\"");
    assertFalse(sanitized.contains("\n"), "回显值不得含换行（防多行日志伪造）：" + sanitized);
  }
}
