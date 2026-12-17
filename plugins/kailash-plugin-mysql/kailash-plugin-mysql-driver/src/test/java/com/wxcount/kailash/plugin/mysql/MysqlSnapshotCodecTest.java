/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql;

import com.wxcount.kailash.plugin.mysql.driver.MysqlSnapshot;
import com.wxcount.kailash.plugin.mysql.driver.MysqlSnapshotCodec;
import com.wxcount.kailash.plugin.mysql.driver.TableDump;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Time;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MysqlSnapshotCodecTest {

  @Test
  void roundtrip_allMappedTypes_classAndValueBothEqual() {

    List<Object> values =
        Arrays.asList(
            null,
            true,
            (short) 7,
            42,
            9_000_000_000L,
            new BigDecimal("12345678901234567890.000001"),
            1.5f,
            -2.25d,
            "donnée-🎉",
            new byte[] {0, (byte) 0xFF, 10},
            Date.valueOf("2026-10-07"),
            Time.valueOf("12:34:56"),
            Timestamp.valueOf("2026-10-07 12:34:56.123456789"),
            LocalDate.of(2026, 10, 7),
            LocalTime.of(12, 34, 56),
            LocalDateTime.of(2026, 10, 7, 12, 34, 56, 789000000));
    MysqlSnapshot snap =
        new MysqlSnapshot(
            "slot-1",
            "kg_abcd1234",
            List.of("t1"),
            Map.of(
                "t1",
                new TableDump(
                    List.of(
                        "c0", "c1", "c2", "c3", "c4", "c5", "c6", "c7", "c8", "c9", "c10", "c11",
                        "c12", "c13", "c14", "c15"),
                    List.of(values))),
            Map.of("t1", 99L),
            null,
            "CREATE TABLE `t1` (\n  `c0` int NOT NULL\n) ENGINE=InnoDB");
    MysqlSnapshot back = MysqlSnapshotCodec.decode(MysqlSnapshotCodec.encode(snap));
    assertThat(back.tableDdls()).isEqualTo(snap.tableDdls());
    assertThat(back.schemaDdl())
        .as("new-format payload round-trips the schema DDL verbatim")
        .isEqualTo(snap.schemaDdl());
    List<Object> backRow = back.tables().get("t1").rows().get(0);
    for (int i = 0; i < values.size(); i++) {
      Object want = values.get(i);
      Object got = backRow.get(i);
      if (want == null) {
        assertThat(got).isNull();
      } else if (want instanceof byte[] wb) {
        assertThat(got).isInstanceOf(byte[].class);
        assertThat((byte[]) got).isEqualTo(wb);
      } else {
        assertThat(got.getClass()).as("col %d class", i).isEqualTo(want.getClass());
        assertThat(got).as("col %d value", i).isEqualTo(want);
      }
    }
    assertThat(back.autoIncrements()).isEqualTo(Map.of("t1", 99L));
    assertThat(back.insertOrder()).isEqualTo(List.of("t1"));
  }

  @Test
  void encode_unmappedType_failFastWithTypeName() {

    TableDump dump = new TableDump(List.of("c"), List.of(List.of(UUID.randomUUID())));
    MysqlSnapshot snap =
        new MysqlSnapshot("s", "db", List.of("t"), Map.of("t", dump), Map.of(), null, null);
    assertThatThrownBy(() -> MysqlSnapshotCodec.encode(snap))
        .hasMessageContaining("UUID");
  }

  @Test
  void decode_unknownTag_failFastWithTagName() {

    byte[] tampered =
        "{\"slotId\":\"s\",\"database\":\"d\",\"insertOrder\":[],\"tables\":{\"t\":{\"columns\":[\"c\"],\"rows\":[[{\"type\":\"WHATEVER\",\"value\":null}]]}},\"autoIncrements\":{}}"
            .getBytes();
    assertThatThrownBy(() -> MysqlSnapshotCodec.decode(tampered)).hasMessageContaining("WHATEVER");
  }

  @Test
  void roundtrip_emptyTables() {
    MysqlSnapshot snap = new MysqlSnapshot("s", "db", List.of(), Map.of(), Map.of(), null, null);
    assertThat(MysqlSnapshotCodec.decode(MysqlSnapshotCodec.encode(snap))).isEqualTo(snap);
  }

  @Test
  void roundtrip_multiRowMultiTable() {
    TableDump t1 =
        new TableDump(
            List.of("id", "name"),

            List.of(Arrays.asList(1, "a"), Arrays.asList(2, null), Arrays.asList(3, "café")));
    TableDump t2 = new TableDump(List.of("b"), List.of(List.of(new byte[] {9})));
    MysqlSnapshot snap =
        new MysqlSnapshot(
            "s", "db", List.of("t1", "t2"), Map.of("t1", t1, "t2", t2), Map.of(), null, null);
    MysqlSnapshot back = MysqlSnapshotCodec.decode(MysqlSnapshotCodec.encode(snap));
    assertThat(back.tables().keySet()).containsExactlyInAnyOrder("t1", "t2");
    assertThat(back.tables().get("t1").rows()).hasSize(3);
  }

  @Test
  void roundtrip_newFormat_schemaDdlKept_tableDdlsRetired() {
    MysqlSnapshot snap =
        new MysqlSnapshot(
            "s",
            "kg-abcdef01",
            List.of("t"),
            Map.of("t", new TableDump(List.of("id"), List.of(List.of(1)))),
            Map.of("t", 2L),
            null,
            "CREATE TABLE `t` (\n  `id` int NOT NULL,\n  PRIMARY KEY (`id`)\n)"
                + " /*!80000 ... */ ENGINE=InnoDB");
    MysqlSnapshot back = MysqlSnapshotCodec.decode(MysqlSnapshotCodec.encode(snap));
    assertThat(back.schemaDdl()).isEqualTo(snap.schemaDdl());
    assertThat(back.tableDdls()).isNull();
    assertThat(back.tables().get("t").rows()).isEqualTo(List.of(List.of(1)));
  }

  @Test
  void decode_oldFormat_tableDdlsKept_schemaDdlNull() {
    byte[] legacy =
        ("{\"slotId\":\"s\",\"database\":\"kg-abcdef01\",\"insertOrder\":[\"t\"],"
                + "\"tables\":{\"t\":{\"columns\":[\"id\"],\"rows\":[[{\"type\":\"INTEGER\",\"value\":\"1\"}]]}},"
                + "\"autoIncrements\":{\"t\":2},\"tableDdls\":{\"t\":\"CREATE TABLE `t` (`id` int)\"}}")
            .getBytes();
    MysqlSnapshot back = MysqlSnapshotCodec.decode(legacy);
    assertThat(back.schemaDdl()).isNull();
    assertThat(back.tableDdls()).containsEntry("t", "CREATE TABLE `t` (`id` int)");
    assertThat(back.autoIncrements()).containsEntry("t", 2L);
    assertThat(back.tables().get("t").rows()).isEqualTo(List.of(List.of(1)));
  }

  @Test
  void roundtrip_largeRowSet_2000Rows() {
    List<List<Object>> rows = new ArrayList<>(2000);
    for (int i = 0; i < 2000; i++) {
      rows.add(
          Arrays.asList(
              i,
              "name-" + i,
              new BigDecimal(i + ".5001"),
              new byte[] {(byte) i, (byte) (i >>> 8), 0x7F},
              i % 2 == 0,
              null,
              9_000_000_000L + i,
              "clé-" + i));
    }
    TableDump dump =
        new TableDump(List.of("id", "name", "amount", "blob", "flag", "memo", "big", "cn"), rows);
    MysqlSnapshot snap =
        new MysqlSnapshot(
            "s", "db", List.of("t"), Map.of("t", dump), Map.of("t", 2000L), null, null);
    MysqlSnapshot back = MysqlSnapshotCodec.decode(MysqlSnapshotCodec.encode(snap));
    List<List<Object>> backRows = back.tables().get("t").rows();
    assertThat(backRows).hasSize(2000);

    for (int i = 0; i < 2000; i++) {
      List<Object> want = rows.get(i);
      List<Object> got = backRows.get(i);
      for (int c = 0; c < want.size(); c++) {
        Object w = want.get(c);
        Object g = got.get(c);
        if (w == null) {
          assertThat(g).as("row %d col %d", i, c).isNull();
        } else if (w instanceof byte[] wb) {
          assertThat(g).as("row %d col %d", i, c).isInstanceOf(byte[].class);
          assertThat((byte[]) g).as("row %d col %d", i, c).isEqualTo(wb);
        } else {
          assertThat(g).as("row %d col %d", i, c).isEqualTo(w);
        }
      }
    }
    assertThat(back.autoIncrements()).isEqualTo(Map.of("t", 2000L));
    assertThat(back.insertOrder()).isEqualTo(List.of("t"));
  }
}
