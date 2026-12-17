/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql;

import com.wxcount.kailash.sdk.dto.SlotSpec;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class MysqlSlotSpecJsonTest {

  private final ObjectMapper mapper =
      new ObjectMapper()
          .rebuild()
          .registerSubtypes(MysqlSlotSpec.class, MysqlSeedSpec.class)
          .build();

  @Test
  void deserialize_databaseNameAndNestedSeed_noCategory_form() throws Exception {

    String json =
        """
        {
          "category":"mysql",
          "databaseName":"it_shared",
          "seed":{"seedSql":["CREATE TABLE notes(id INT)","INSERT INTO notes VALUES(1)"]}
        }
        """;
    SlotSpec spec = mapper.readValue(json, SlotSpec.class);
    assertInstanceOf(MysqlSlotSpec.class, spec);
    MysqlSlotSpec mysql = (MysqlSlotSpec) spec;
    assertEquals("it_shared", mysql.databaseName());
    assertNotNull(mysql.seed());
    assertEquals(2, mysql.seed().seedSql().size());
    assertEquals("CREATE TABLE notes(id INT)", mysql.seed().seedSql().get(0));
  }

  @Test
  void deserialize_databaseNameAndNestedSeed_withCategory_form() throws Exception {

    String json =
        """
        {
          "category":"mysql",
          "databaseName":"it_shared",
          "seed":{"category":"mysql","seedSql":["CREATE TABLE notes(id INT)"]}
        }
        """;
    MysqlSlotSpec mysql = (MysqlSlotSpec) mapper.readValue(json, SlotSpec.class);
    assertNotNull(mysql.seed());
    assertEquals(1, mysql.seed().seedSql().size());
  }

  @Test
  void deserialize_nullDatabaseName_nullSeedDefaults() throws Exception {

    String json =
        """
        {"category":"mysql"}
        """;
    MysqlSlotSpec mysql = (MysqlSlotSpec) mapper.readValue(json, SlotSpec.class);
    assertNull(mysql.databaseName());
    assertNotNull(mysql.seed());
    assertEquals(List.of(), mysql.seed().seedSql());
  }

  @Test
  void serialize_roundTripPreservesDatabaseNameAndSeed() throws Exception {
    MysqlSeedSpec seed = new MysqlSeedSpec(List.of("CREATE TABLE t(id INT)"));
    MysqlSlotSpec original = new MysqlSlotSpec("it_shared", seed, null);
    String json = mapper.writeValueAsString(original);
    MysqlSlotSpec roundTrip = (MysqlSlotSpec) mapper.readValue(json, SlotSpec.class);
    assertEquals("it_shared", roundTrip.databaseName());
    assertEquals(1, roundTrip.seed().seedSql().size());
  }

  @Test
  void serialize_roundTripNullDatabaseName() throws Exception {
    MysqlSlotSpec original = new MysqlSlotSpec(null, null, null);
    String json = mapper.writeValueAsString(original);
    MysqlSlotSpec roundTrip = (MysqlSlotSpec) mapper.readValue(json, SlotSpec.class);
    assertNull(roundTrip.databaseName());
    assertEquals(List.of(), roundTrip.seed().seedSql());
  }

  @Test
  void serialize_roundTripPreservesCreateSchemaPrivilege() throws Exception {
    MysqlSlotSpec original = new MysqlSlotSpec(null, new MysqlSeedSpec(List.of()), Boolean.TRUE);
    String json = mapper.writeValueAsString(original);
    MysqlSlotSpec roundTrip = (MysqlSlotSpec) mapper.readValue(json, SlotSpec.class);
    assertEquals(Boolean.TRUE, roundTrip.createSchemaPrivilege());
  }

  @Test
  void deserialize_missingCreateSchemaPrivilege_defaultsNull() throws Exception {

    String json =
        """
        {"category":"mysql"}
        """;
    MysqlSlotSpec mysql = (MysqlSlotSpec) mapper.readValue(json, SlotSpec.class);
    assertNull(mysql.createSchemaPrivilege());
  }

  @Test
  void categoryIsMysql() {
    MysqlSlotSpec spec = new MysqlSlotSpec("s1", new MysqlSeedSpec(List.of()), null);
    assertEquals("mysql", spec.category());
  }

  @Test
  void resourceName_isPendingPlaceholder() {

    MysqlSlotSpec spec = new MysqlSlotSpec(null, null, null);
    assertEquals("mysql-pending-slot-42", spec.resourceName("slot-42"));
  }

  @Test
  void twoArgConstructor_defaultsCreateSchemaPrivilegeNull() {

    MysqlSlotSpec spec = new MysqlSlotSpec("it_shared", new MysqlSeedSpec(List.of()));
    assertEquals("it_shared", spec.databaseName());
    assertNull(spec.createSchemaPrivilege());
    assertEquals(List.of(), spec.seed().seedSql());
  }
}
