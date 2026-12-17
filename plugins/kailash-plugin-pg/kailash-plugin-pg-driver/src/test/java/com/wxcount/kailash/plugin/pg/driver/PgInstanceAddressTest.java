/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg.driver;

import com.wxcount.common.exception.BadRequestException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;

class PgInstanceAddressTest {

  @Test
  void parse_registeredForm_allFields() {
    PgInstanceAddress address = PgInstanceAddress.parse("jdbc:postgresql://ut:5432/kailash");
    assertThat(address.host()).isEqualTo("ut");
    assertThat(address.port()).isEqualTo(5432);
    assertThat(address.database()).isEqualTo("kailash");
    assertThat(address.parameters()).isNull();
  }

  @Test
  void parse_composeRegistrationForm() {
    PgInstanceAddress address =
        PgInstanceAddress.parse("jdbc:postgresql://192.168.6.10:15432/kailash");
    assertThat(address.host()).isEqualTo("192.168.6.10");
    assertThat(address.port()).isEqualTo(15432);
    assertThat(address.database()).isEqualTo("kailash");
  }

  @Test
  void parse_queryParametersPreservedInOrder() {
    PgInstanceAddress address =
        PgInstanceAddress.parse(
            "jdbc:postgresql://ut:5432/kailash?sslmode=require&connectTimeout=5");
    assertThat(address.parameters())
        .containsExactly(entry("sslmode", "require"), entry("connectTimeout", "5"));
  }

  @Test
  void parse_portlessUrl_portNull() {
    PgInstanceAddress address = PgInstanceAddress.parse("jdbc:postgresql://ut/kailash");
    assertThat(address.host()).isEqualTo("ut");
    assertThat(address.port()).isNull();
    assertThat(address.database()).isEqualTo("kailash");
  }

  @Test
  void parse_ipv6BracketedHost() {
    PgInstanceAddress address = PgInstanceAddress.parse("jdbc:postgresql://[::1]:5432/kailash");
    assertThat(address.host()).isEqualTo("::1");
    assertThat(address.port()).isEqualTo(5432);
    assertThat(address.database()).isEqualTo("kailash");
  }

  @Test
  void parse_emptyParameterValue_keptAsEmptyString() {
    PgInstanceAddress address =
        PgInstanceAddress.parse("jdbc:postgresql://ut:5432/kailash?sslmode=");
    assertThat(address.parameters()).containsExactly(entry("sslmode", ""));
  }

  @Test
  void parse_instanceUrlCarryingOptions_failFast() {
    assertThatThrownBy(
            () ->
                PgInstanceAddress.parse(
                    "jdbc:postgresql://ut:5432/kailash?options=-c%20geqo%3Doff"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("options");
  }

  @Test
  void parse_instanceUrlCarryingBareOptionsKey_failFast() {
    assertThatThrownBy(() -> PgInstanceAddress.parse("jdbc:postgresql://ut:5432/kailash?options"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("options");
  }

  @Test
  void parse_optionsKeyAmongOtherParameters_failFast() {
    assertThatThrownBy(
            () ->
                PgInstanceAddress.parse(
                    "jdbc:postgresql://ut:5432/kailash?sslmode=require&options=x"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("options");
  }

  @Test
  void parse_percentEncodedValue_failFast() {
    assertThatThrownBy(
            () ->
                PgInstanceAddress.parse(
                    "jdbc:postgresql://ut:5432/kailash?sslmode=require&application_name=a%20b"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("percent-encoded");
  }

  @Test
  void parse_instanceUrlCarryingUserKey_failFast() {
    assertThatThrownBy(
            () ->
                PgInstanceAddress.parse(
                    "jdbc:postgresql://ut:5432/kailash?user=admin&sslmode=require"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("credentials")
        .hasMessageContaining("adminCredentials");
  }

  @Test
  void parse_instanceUrlCarryingPasswordKey_failFast() {
    assertThatThrownBy(
            () -> PgInstanceAddress.parse("jdbc:postgresql://ut:5432/kailash?password=s3cret"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("credentials")
        .hasMessageContaining("adminCredentials");
  }

  @Test
  void parse_instanceUrlCarryingUserAndPasswordKeys_failFast() {
    assertThatThrownBy(
            () -> PgInstanceAddress.parse("jdbc:postgresql://ut:5432/kailash?user&password=s3cret"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("credentials")
        .hasMessageContaining("adminCredentials");
  }

  @Test
  void parse_nonPgUrl_failFast() {
    assertThatThrownBy(() -> PgInstanceAddress.parse("jdbc:mysql://ut:3306/"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("registered form");
    assertThatThrownBy(() -> PgInstanceAddress.parse("http://ut:5432"))
        .isInstanceOf(BadRequestException.class);
    assertThatThrownBy(() -> PgInstanceAddress.parse(null)).isInstanceOf(BadRequestException.class);
  }

  @Test
  void parse_missingDatabase_failFast() {
    assertThatThrownBy(() -> PgInstanceAddress.parse("jdbc:postgresql://ut:5432"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("database");
    assertThatThrownBy(() -> PgInstanceAddress.parse("jdbc:postgresql://ut:5432/"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("database");
  }

  @Test
  void parse_nonNumericPort_failFast() {
    assertThatThrownBy(() -> PgInstanceAddress.parse("jdbc:postgresql://ut:abc/kailash"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("port");
  }

  @Test
  void parse_emptyHost_failFast() {
    assertThatThrownBy(() -> PgInstanceAddress.parse("jdbc:postgresql://:5432/kailash"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("host");
  }
}
