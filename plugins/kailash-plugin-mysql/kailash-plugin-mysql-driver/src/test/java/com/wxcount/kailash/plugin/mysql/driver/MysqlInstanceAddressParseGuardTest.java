/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql.driver;

import com.wxcount.common.exception.BadRequestException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MysqlInstanceAddressParseGuardTest {

  @Test
  @DisplayName("happy path: jdbc:mysql://host:port/ → InstanceAddress(host, port)")
  void happyPath() {
    MysqlSlotLifecycle.InstanceAddress address =
        MysqlSlotLifecycle.InstanceAddress.parse("jdbc:mysql://10.0.0.7:13306/");

    assertThat(address.host()).isEqualTo("10.0.0.7");
    assertThat(address.port()).isEqualTo(13306);
  }

  @Test
  @DisplayName("no port → InstanceAddress(host, null)（透传，Connector/J 回落默认 3306）")
  void noPort_passesThroughNull() {
    MysqlSlotLifecycle.InstanceAddress address =
        MysqlSlotLifecycle.InstanceAddress.parse("jdbc:mysql://db.internal/");

    assertThat(address.host()).isEqualTo("db.internal");
    assertThat(address.port()).isNull();
  }

  @Test
  @DisplayName("IPv6 bracketed host parses without brackets（parser 剥方括号）")
  void ipv6Host_parses() {
    MysqlSlotLifecycle.InstanceAddress address =
        MysqlSlotLifecycle.InstanceAddress.parse("jdbc:mysql://[::1]:13306/");

    assertThat(address.host()).isEqualTo("::1");
    assertThat(address.port()).isEqualTo(13306);
  }

  @Test
  @DisplayName("null / non-jdbc prefix → 400")
  void nullOrWrongPrefix_rejected() {
    assertThatThrownBy(() -> MysqlSlotLifecycle.InstanceAddress.parse(null))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("must be the registered form jdbc:mysql://");
    assertThatThrownBy(() -> MysqlSlotLifecycle.InstanceAddress.parse("mysql://host:3306/"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("must be the registered form jdbc:mysql://");
  }

  @Test
  @DisplayName("postgresql scheme registered to a mysql instance → 400（prefix 守卫先于 parser）")
  void postgresqlScheme_rejected() {
    assertThatThrownBy(() -> MysqlSlotLifecycle.InstanceAddress.parse("jdbc:postgresql://h:5432/"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("must be the registered form jdbc:mysql://")
        .hasMessageContaining("jdbc:postgresql://h:5432/");
  }

  @Test
  @DisplayName("unterminated IPv6 bracket → 400（parser 消息经转译保留原语义）")
  void unterminatedIpv6Bracket_rejected() {
    assertThatThrownBy(() -> MysqlSlotLifecycle.InstanceAddress.parse("jdbc:mysql://[::1:3306/"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("unterminated IPv6 bracket");
  }

  @Test
  @DisplayName("empty host → 400（parser 消息经转译保留原语义）")
  void emptyHost_rejected() {
    assertThatThrownBy(() -> MysqlSlotLifecycle.InstanceAddress.parse("jdbc:mysql://:3306/"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("empty host");
  }

  @Test
  @DisplayName("non-numeric port → 400（parser 消息经转译保留原语义）")
  void nonNumericPort_rejected() {
    assertThatThrownBy(() -> MysqlSlotLifecycle.InstanceAddress.parse("jdbc:mysql://10.0.0.7:abc/"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("port is not a number");
  }

  @Test
  @DisplayName(
      "I2: query with port (jdbc:mysql://h:3306?useSSL=false) → 400（曾误报 port is not a number）")
  void queryWithPort_rejected() {
    assertThatThrownBy(
            () -> MysqlSlotLifecycle.InstanceAddress.parse("jdbc:mysql://h:3306?useSSL=false"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("query string")
        .hasMessageContaining("jdbc:mysql://h:3306?useSSL=false");
  }

  @Test
  @DisplayName("I2: query without port (jdbc:mysql://h?useSSL=false) → 400（曾静默产出脏 host）")
  void queryWithoutPort_rejected() {
    assertThatThrownBy(
            () -> MysqlSlotLifecycle.InstanceAddress.parse("jdbc:mysql://h?useSSL=false"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("query string");
  }

  @Test
  @DisplayName("I2: path + query (jdbc:mysql://h:3306/db?useSSL=false) → 400")
  void pathWithQuery_rejected() {
    assertThatThrownBy(
            () -> MysqlSlotLifecycle.InstanceAddress.parse("jdbc:mysql://h:3306/db?useSSL=false"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("query string");
  }

  @Test
  @DisplayName("userinfo in the registered endpoint → 400（admin 凭证走 adminCredentials，不走 URL）")
  void userinfo_rejected() {
    assertThatThrownBy(
            () -> MysqlSlotLifecycle.InstanceAddress.parse("jdbc:mysql://root:pw@h:3306/"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("userinfo")
        .hasMessageContaining("jdbc:mysql://root:pw@h:3306/");
  }

  @Test
  @DisplayName("comma-separated multi-host → 400（parser 单 host 契约，曾静默产出脏 host）")
  void multiHost_rejected() {
    assertThatThrownBy(() -> MysqlSlotLifecycle.InstanceAddress.parse("jdbc:mysql://h1,h2/"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("multi-host");
  }

  @Test
  @DisplayName("unbracketed IPv6 literal → 400（RFC 3986：非括号 host 不允许冒号）")
  void unbracketedIpv6_rejected() {
    assertThatThrownBy(() -> MysqlSlotLifecycle.InstanceAddress.parse("jdbc:mysql://::1/"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("bracket an IPv6 literal");
  }
}
