/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MysqlSeedSpecJsonTest {

  private final ObjectMapper mapper =
      new ObjectMapper().rebuild().registerSubtypes(MysqlSeedSpec.class).build();

  @Test
  void mysqlCategoryDispatchesToMysqlSeedSpec() throws Exception {
    String json =
        """
        {"category":"mysql","seedSql":["CREATE TABLE t(id INT)"]}
        """;
    SeedSpec spec = mapper.readValue(json, SeedSpec.class);
    assertInstanceOf(MysqlSeedSpec.class, spec);
    assertEquals("mysql", spec.category());
    assertEquals("CREATE TABLE t(id INT)", ((MysqlSeedSpec) spec).seedSql().get(0));
  }

  @Test
  void mysqlSeedSpec_nullSeedSqlDefaultsToEmpty() {
    MysqlSeedSpec spec = new MysqlSeedSpec(null);
    assertEquals(List.of(), spec.seedSql());
  }

  @Test
  void mysqlSeedSpec_isEmptyReflectsSeedSql() {
    assertTrue(new MysqlSeedSpec(null).isEmpty());
    assertTrue(new MysqlSeedSpec(List.of()).isEmpty());
    assertFalse(new MysqlSeedSpec(List.of("SELECT 1")).isEmpty());
    assertEquals(2, new MysqlSeedSpec(List.of("SELECT 1", "SELECT 2")).seedEntryCount());
  }

  @Test
  void mysqlSeedSpec_nullElement_rejectedWithClearMessage() {
    BadRequestException ex =
        assertThrows(
            BadRequestException.class,
            () -> new MysqlSeedSpec(Arrays.asList("SELECT 1", null, "SELECT 2")));
    assertEquals("seedSql must not contain null elements: index=1", ex.getMessage());
  }

  @Test
  void mysqlSeedSpec_defensiveCopy_sourceMutationDoesNotLeak() {
    List<String> source = new ArrayList<>(List.of("SELECT 1"));
    MysqlSeedSpec spec = new MysqlSeedSpec(source);

    source.add("SELECT 2");

    assertEquals(List.of("SELECT 1"), spec.seedSql());
  }

  @Test
  void deserializeNullElement_rejectedWithClearMessage() {
    String json = "{\"category\":\"mysql\",\"seedSql\":[\"SELECT 1\",null]}";

    Exception ex = assertThrows(Exception.class, () -> mapper.readValue(json, SeedSpec.class));
    Throwable root = ex;
    while (root.getCause() != null) {
      root = root.getCause();
    }
    assertTrue(
        root instanceof BadRequestException
            && root.getMessage().contains("seedSql must not contain null elements: index=1"),
        "expected root cause BadRequestException with index-named message, got: " + ex);
  }
}
