/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import com.wxcount.kailash.engine.config.KailashMetaJson;
import com.wxcount.kailash.plugin.pg.PgConnection;
import com.wxcount.kailash.sdk.dto.ResourceConnection;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ResourceConnectionJsonConverterTest {

  @BeforeAll
  static void installMapper() {

    KailashMetaJson.install(JsonMapper.builder().registerSubtypes(PgConnection.class).build());
  }

  @Test
  void connectionRoundTripPreservesSubtypeAndFields() {
    ResourceConnectionJsonConverter converter = new ResourceConnectionJsonConverter();
    PgConnection connection =
        new PgConnection(
            "postgresql", "127.0.0.1", 15432, "kailash", "kg_a1b2c3d4,public", Map.of());
    String json = converter.convertToDatabaseColumn(connection);
    assertThat(json).contains("\"category\":\"postgresql\"");
    assertThat(json).contains("\"searchPath\":\"kg_a1b2c3d4,public\"");
    ResourceConnection back = converter.convertToEntityAttribute(json);
    assertThat(back).isInstanceOf(PgConnection.class);
    assertThat(back.scheme()).isEqualTo("postgresql");
    assertThat(back.host()).isEqualTo("127.0.0.1");
    assertThat(back.port()).isEqualTo(15432);
    assertThat(((PgConnection) back).database()).isEqualTo("kailash");
    assertThat(((PgConnection) back).searchPath()).isEqualTo("kg_a1b2c3d4,public");
  }

  @Test
  void nullConnectionAndNullJsonBothMapToNull() {
    ResourceConnectionJsonConverter converter = new ResourceConnectionJsonConverter();
    assertThat(converter.convertToDatabaseColumn(null)).isNull();
    assertThat(converter.convertToEntityAttribute(null)).isNull();
  }

  @Test
  void corruptJsonFailsFastInsteadOfReturningNull() {
    ResourceConnectionJsonConverter converter = new ResourceConnectionJsonConverter();
    assertThatThrownBy(
            () -> converter.convertToEntityAttribute("{\"category\":\"never-registered\"}"))
        .isInstanceOf(com.wxcount.common.exception.InternalErrorException.class)
        .hasMessageContaining("corrupt connection json");
  }
}
