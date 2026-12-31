/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConnectionUrlsTest {

  @Test
  @DisplayName("hostPort: 普通主机 + 端口 / 缺端口")
  void hostPort_plainAndNullPort() {
    assertEquals("db.example.com:15432", ConnectionUrls.hostPort("db.example.com", 15432));
    assertEquals("db.example.com", ConnectionUrls.hostPort("db.example.com", null));
    assertNull(ConnectionUrls.hostPort(null, 5432));
    assertNull(ConnectionUrls.hostPort(null, null));
  }

  @Test
  @DisplayName("hostPort: IPv6 地址加方括号（含/不含端口两种形态）")
  void hostPort_ipv6Bracketed() {
    assertEquals("[::1]:5432", ConnectionUrls.hostPort("::1", 5432));
    assertEquals("[2001:db8::1]", ConnectionUrls.hostPort("2001:db8::1", null));
  }

  @Test
  @DisplayName("encode: 特殊字符逐个编码，空格为 %20（非 +）")
  void encode_specialCharacters() {
    assertEquals("p%40ss%20w%3Ard%2F1", ConnectionUrls.encode("p@ss w:rd/1"));
    assertEquals("a%26b%3Dc%23d%3Fe", ConnectionUrls.encode("a&b=c#d?e"));
    assertEquals("%25", ConnectionUrls.encode("%"));
  }

  @Test
  @DisplayName("encode: unreserved 白名单字符原样（不产生无害转义）")
  void encode_safeCharactersUnchanged() {
    assertEquals("kg_a1b2c3d4", ConnectionUrls.encode("kg_a1b2c3d4"));
    assertEquals("ku-1.~x", ConnectionUrls.encode("ku-1.~x"));
    assertEquals("", ConnectionUrls.encode(""));
    assertNull(ConnectionUrls.encode(null));
  }

  @Test
  @DisplayName("encode: 非 ASCII 按 UTF-8 逐字节编码")
  void encode_utf8() {
    assertEquals("%E7%AE%A1%E7%A0%81", ConnectionUrls.encode("管码"));
  }

  @Test
  @DisplayName("queryString: PG options 值编码后恰为设计钉死的 -c%20search_path%3D<schema>%2Cpublic 形态")
  void queryString_pgOptionsPinnedForm() {
    Map<String, String> params = new LinkedHashMap<>();
    params.put("options", "-c search_path=kg_a1b2c3d4_demo,public");
    assertEquals(
        "options=-c%20search_path%3Dkg_a1b2c3d4_demo%2Cpublic", ConnectionUrls.queryString(params));
  }

  @Test
  @DisplayName("queryString: 多参数保序拼接、值各编码一次；null 值参数整对跳过")
  void queryString_orderAndNullSkipping() {
    Map<String, String> params = new LinkedHashMap<>();
    params.put("user", "ku@x");
    params.put("password", "p w");
    params.put("options", null);
    assertEquals("user=ku%40x&password=p%20w", ConnectionUrls.queryString(params));
    assertEquals("", ConnectionUrls.queryString(new LinkedHashMap<>()));
    assertEquals("", ConnectionUrls.queryString(null));
  }

  @Test
  @DisplayName("PG jdbcAuth 拼装：凭证进 query 的 user/password（pgjdbc 忽略 userinfo 的实测依据形态）")
  void postgresqlJdbcAuth_assembly() {
    Map<String, String> params = new LinkedHashMap<>();
    params.put("user", "ku_a1b2c3d4");
    params.put("password", "p@ss word");
    params.put("options", "-c search_path=kg_a1b2c3d4_demo,public");
    String url =
        ConnectionUrls.withQuery(
            "jdbc:postgresql://"
                + ConnectionUrls.hostPort("10.0.0.8", 15432)
                + "/"
                + ConnectionUrls.encode("kailash"),
            ConnectionUrls.queryString(params));
    assertEquals(
        "jdbc:postgresql://10.0.0.8:15432/kailash"
            + "?user=ku_a1b2c3d4&password=p%40ss%20word"
            + "&options=-c%20search_path%3Dkg_a1b2c3d4_demo%2Cpublic",
        url);
  }

  @Test
  @DisplayName("libpqAuth 拼装：凭证进 userinfo，user/password 各编码一次（: 不破分隔）")
  void libpqAuth_assembly() {
    String url =
        ConnectionUrls.withUserinfo(
            "postgresql://10.0.0.8:15432/kailash?options=x", "ku_a1b2c3d4", "p@ss:w rd");
    assertEquals("postgresql://ku_a1b2c3d4:p%40ss%3Aw%20rd@10.0.0.8:15432/kailash?options=x", url);
  }

  @Test
  @DisplayName("withUserinfo: password 为 null 时只带 user；user 为 null 时原样返回")
  void withUserinfo_nullComponents() {
    assertEquals(
        "postgresql://ku@10.0.0.8:5432/db",
        ConnectionUrls.withUserinfo("postgresql://10.0.0.8:5432/db", "ku", null));
    assertEquals(
        "postgresql://10.0.0.8:5432/db",
        ConnectionUrls.withUserinfo("postgresql://10.0.0.8:5432/db", null, "pw"));
  }

  @Test
  @DisplayName("IPv6 完整 URL：hostPort 方括号拼进 authority")
  void ipv6_fullUrlAssembly() {
    String url =
        ConnectionUrls.withQuery(
            "postgresql://"
                + ConnectionUrls.hostPort("::1", 5432)
                + "/"
                + ConnectionUrls.encode("db"),
            ConnectionUrls.queryString(Map.of("sslmode", "require")));
    assertEquals("postgresql://[::1]:5432/db?sslmode=require", url);
  }

  @Test
  @DisplayName("withQuery: 空 query 不追加问号")
  void withQuery_emptyQueryLeavesUrlIntact() {
    assertEquals("redis://h:6379/3", ConnectionUrls.withQuery("redis://h:6379/3", ""));
    assertEquals("redis://h:6379/3", ConnectionUrls.withQuery("redis://h:6379/3", null));
  }

  @Test
  @DisplayName("maskAuthUrl: userinfo 与 query 两种带密形式同时脱敏，其余参数原样")
  void maskAuthUrl_bothFormsMasked() {
    assertEquals(
        "postgresql://***@10.0.0.8:5432/db?user=***&password=***&options=sslmode%3Drequire",
        ConnectionUrls.maskAuthUrl(
            "postgresql://ku:p%40ss@10.0.0.8:5432/db"
                + "?user=ku&password=p%40ss&options=sslmode%3Drequire"));
  }

  @Test
  @DisplayName("maskAuthUrl: query-only 带密形式（PG jdbcAuth）脱敏后密码不出现")
  void maskAuthUrl_queryOnlyMasked() {
    String masked =
        ConnectionUrls.maskAuthUrl(
            "jdbc:postgresql://h:5432/db?user=ku&password=plain-pw&options=o");
    assertEquals("jdbc:postgresql://h:5432/db?user=***&password=***&options=o", masked);
    assertFalse(masked.contains("plain-pw"));
  }

  @Test
  @DisplayName("maskAuthUrl: 仅 userinfo 带 query 的形态（amqp vhost 含编码后的 /）")
  void maskAuthUrl_userinfoOnlyMasked() {
    assertEquals(
        "amqp://***@h:5672/%2Fvhost", ConnectionUrls.maskAuthUrl("amqp://ku:pw@h:5672/%2Fvhost"));
  }

  @Test
  @DisplayName("maskAuthUrl: 无密 URL 原样（无 userinfo、query 里无 user/password 参数）")
  void maskAuthUrl_plainUrlUntouched() {
    String plain = "jdbc:postgresql://h:5432/db?options=-c%20search_path%3Dkg%2Cpublic";
    assertEquals(plain, ConnectionUrls.maskAuthUrl(plain));
  }

  @Test
  @DisplayName("maskAuthUrl: 无路径直接跟 query 时，authority 结束位置识别 ?")
  void maskAuthUrl_queryWithoutPathMasksUserinfoAndQueryCredentials() {
    assertEquals(
        "jdbc:postgresql://***@pg:5432?user=***&password=***",
        ConnectionUrls.maskAuthUrl("jdbc:postgresql://role:SECRET@pg:5432?user=a&password=b"));
  }

  @Test
  @DisplayName("maskAuthUrl: 无路径直接跟 fragment 时，authority 结束位置识别 #")
  void maskAuthUrl_fragmentWithoutPathMasksUserinfoOnly() {
    assertEquals(
        "jdbc:postgresql://***@pg:5432#fragment@value",
        ConnectionUrls.maskAuthUrl("jdbc:postgresql://role:SECRET@pg:5432#fragment@value"));
  }

  @Test
  @DisplayName("maskAuthUrl: masks query credentials before a fragment and preserves the fragment")
  void maskAuthUrl_queryBeforeFragmentMasksCredentialsAndPreservesFragment() {
    assertEquals(
        "jdbc:postgresql://***@pg:5432/db?user=***&password=***#fragment",
        ConnectionUrls.maskAuthUrl(
            "jdbc:postgresql://role:SECRET@pg:5432/db?user=a&password=b#fragment"));
  }

  @Test
  @DisplayName("maskAuthUrl: leaves query-like text inside a fragment unchanged")
  void maskAuthUrl_queryLikeFragmentRemainsUnchanged() {
    assertEquals(
        "jdbc:postgresql://***@pg:5432/db#fragment?user=a&password=b",
        ConnectionUrls.maskAuthUrl(
            "jdbc:postgresql://role:SECRET@pg:5432/db#fragment?user=a&password=b"));
  }

  @Test
  @DisplayName("maskAuthUrl: @ 只出现在 query 值里时不误伤（authority 无 userinfo）")
  void maskAuthUrl_atSignInQueryValueNotMistakenForUserinfo() {
    String url = "http://h:9200/idx/_search?q=a@b";
    assertEquals(url, ConnectionUrls.maskAuthUrl(url));
  }

  @Test
  @DisplayName("maskAuthUrls: 只脱敏 Auth 后缀键、无密键原样、键序保持；密码全文不出现")
  void maskAuthUrls_maskOnlyAuthSuffixKeysAndPreserveOrder() {
    Map<String, String> urls = new LinkedHashMap<>();
    urls.put("jdbc", "jdbc:postgresql://h:5432/db?options=o");
    urls.put("jdbcAuth", "jdbc:postgresql://h:5432/db?user=ku&password=plain-pw");
    urls.put("libpq", "postgresql://h:5432/db?options=o");
    urls.put("libpqAuth", "postgresql://ku:plain-pw@h:5432/db");

    Map<String, String> masked = ConnectionUrls.maskAuthUrls(urls);
    assertEquals(List.of("jdbc", "jdbcAuth", "libpq", "libpqAuth"), List.copyOf(masked.keySet()));
    assertEquals("jdbc:postgresql://h:5432/db?options=o", masked.get("jdbc"));
    assertEquals("postgresql://h:5432/db?options=o", masked.get("libpq"));
    assertEquals("jdbc:postgresql://h:5432/db?user=***&password=***", masked.get("jdbcAuth"));
    assertEquals("postgresql://***@h:5432/db", masked.get("libpqAuth"));
    String text = masked.toString();
    assertFalse(text.contains("plain-pw"), "脱敏结果泄漏密码: " + text);
    assertTrue(text.contains("***"));
  }

  @Test
  @DisplayName("maskAuthUrls: null map 与 null 值的安全形态")
  void maskAuthUrls_nullSafe() {
    assertNull(ConnectionUrls.maskAuthUrls(null));
    Map<String, String> urls = new LinkedHashMap<>();
    urls.put("jdbcAuth", null);
    urls.put("jdbc", "redis://h:6379");
    Map<String, String> masked = ConnectionUrls.maskAuthUrls(urls);
    assertNull(masked.get("jdbcAuth"));
    assertEquals("redis://h:6379", masked.get("jdbc"));
  }

  @Test
  @DisplayName("maskAuthUrl: 非 Auth 键语义由调用方控制——本方法自身对无 @ 无 user/password 的 URL 恒原样")
  void maskAuthUrl_nullAndEmpty() {
    assertNull(ConnectionUrls.maskAuthUrl(null));
    assertEquals("", ConnectionUrls.maskAuthUrl(""));
  }
}
