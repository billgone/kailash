/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg;

import com.wxcount.kailash.sdk.dto.SlotSpec;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class PgSlotSpecJsonTest {

  private final ObjectMapper mapper =
      new ObjectMapper().rebuild().registerSubtypes(PgSlotSpec.class, PgSeedSpec.class).build();

  @Test
  void deserialize_schemaSuffixAndNestedSeed_noCategory_form() throws Exception {

    String json =
        """
        {
          "category":"postgresql",
          "schemaSuffix":"tenant_demo_kb",
          "seed":{"seedSql":["CREATE TABLE notes(id INT)","INSERT INTO notes VALUES(1)"]}
        }
        """;
    SlotSpec spec = mapper.readValue(json, SlotSpec.class);
    assertInstanceOf(PgSlotSpec.class, spec);
    PgSlotSpec pg = (PgSlotSpec) spec;
    assertEquals("tenant_demo_kb", pg.schemaSuffix());
    assertNotNull(pg.seed());
    assertEquals(2, pg.seed().seedSql().size());
    assertEquals("CREATE TABLE notes(id INT)", pg.seed().seedSql().get(0));
  }

  @Test
  void deserialize_schemaSuffixAndNestedSeed_withCategory_form() throws Exception {

    String json =
        """
        {
          "category":"postgresql",
          "schemaSuffix":"tenant_demo_kb",
          "seed":{"category":"postgresql","seedSql":["CREATE TABLE notes(id INT)"]}
        }
        """;
    PgSlotSpec pg = (PgSlotSpec) mapper.readValue(json, SlotSpec.class);
    assertNotNull(pg.seed());
    assertEquals(1, pg.seed().seedSql().size());
  }

  @Test
  void deserialize_nullSeedSqlDefaultsToEmpty() throws Exception {
    String json =
        """
        {
          "category":"postgresql",
          "schemaSuffix":"tenant_demo_kb"
        }
        """;
    PgSlotSpec pg = (PgSlotSpec) mapper.readValue(json, SlotSpec.class);
    assertEquals(List.of(), pg.seed().seedSql());
  }

  @Test
  void serialize_roundTripPreservesSchemaSuffixAndSeed() throws Exception {
    PgSeedSpec seed = new PgSeedSpec(List.of("CREATE TABLE t(id INT)"));
    PgSlotSpec original = new PgSlotSpec("tenant_demo_kb", seed, null);
    String json = mapper.writeValueAsString(original);
    PgSlotSpec roundTrip = (PgSlotSpec) mapper.readValue(json, SlotSpec.class);
    assertEquals("tenant_demo_kb", roundTrip.schemaSuffix());
    assertEquals(1, roundTrip.seed().seedSql().size());
  }

  @Test
  void serialize_roundTripPreservesCreateSchemaPrivilege() throws Exception {
    PgSlotSpec original = new PgSlotSpec("tenant_demo_kb", new PgSeedSpec(List.of()), Boolean.TRUE);
    String json = mapper.writeValueAsString(original);
    PgSlotSpec roundTrip = (PgSlotSpec) mapper.readValue(json, SlotSpec.class);
    assertEquals(Boolean.TRUE, roundTrip.createSchemaPrivilege());
  }

  @Test
  void deserialize_missingCreateSchemaPrivilege_defaultsNull() throws Exception {

    String json =
        """
        {
          "category":"postgresql",
          "schemaSuffix":"tenant_demo_kb"
        }
        """;
    PgSlotSpec pg = (PgSlotSpec) mapper.readValue(json, SlotSpec.class);
    assertNull(pg.createSchemaPrivilege());
  }

  @Test
  void categoryIsPostgresql() {
    PgSlotSpec spec = new PgSlotSpec("s1", new PgSeedSpec(List.of()), null);
    assertEquals("postgresql", spec.category());
  }

  @Test
  void resourceName_isPlaceholder_overriddenByDriver() {
    PgSlotSpec spec = new PgSlotSpec("s1", new PgSeedSpec(List.of()), null);
    assertEquals("pg-pending-slot-123", spec.resourceName("slot-123"));
  }

  @Test
  void twoArgConstructor_defaultsCreateSchemaPrivilegeNull() {

    PgSlotSpec spec = new PgSlotSpec("tenant_x", new PgSeedSpec(List.of()));
    assertEquals("tenant_x", spec.schemaSuffix());
    assertNull(spec.createSchemaPrivilege());
    assertEquals(List.of(), spec.seed().seedSql());
  }
}
