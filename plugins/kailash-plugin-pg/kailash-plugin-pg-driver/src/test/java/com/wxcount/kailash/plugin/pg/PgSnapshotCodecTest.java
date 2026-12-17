/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg;

import com.wxcount.kailash.plugin.pg.driver.FkConstraint;
import com.wxcount.kailash.plugin.pg.driver.FkCycleBatch;
import com.wxcount.kailash.plugin.pg.driver.PgSequenceState;
import com.wxcount.kailash.plugin.pg.driver.PgSnapshot;
import com.wxcount.kailash.plugin.pg.driver.PgSnapshotCodec;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.core.JacksonException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PgSnapshotCodecTest {

  @Test
  void roundtrip_typical_withSchemaDdl() {
    PgSnapshot snap =
        new PgSnapshot(
            "slot-1",
            "kg_abcd1234",
            Map.of("t1", "1\thello\n", "t2", ""),
            Map.of(
                "seq_a", new PgSequenceState(41L, true), "seq_b", new PgSequenceState(0L, false)),
            List.of("t1", "t2"),
            "-- PostgreSQL database dump\nCREATE TABLE kg_abcd1234.t1 (id int);");
    assertThat(PgSnapshotCodec.decode(PgSnapshotCodec.encode(snap))).isEqualTo(snap);
  }

  @Test
  void roundtrip_empty() {
    PgSnapshot snap = new PgSnapshot("slot-2", "kg_empty00", Map.of(), Map.of(), List.of(), null);
    assertThat(PgSnapshotCodec.decode(PgSnapshotCodec.encode(snap))).isEqualTo(snap);
  }

  @Test
  void roundtrip_multilineCsvPreserved() {
    String csv = "1\t\"line1\nline2\"\t\\N\n2\ttexte-café\t\\\\path\n";
    PgSnapshot snap =
        new PgSnapshot("s", "kg_x", Map.of("t", csv), Map.of(), List.of("t"), "-- ddl");
    assertThat(PgSnapshotCodec.decode(PgSnapshotCodec.encode(snap)).tableDumps().get("t"))
        .isEqualTo(csv);
  }

  @Test
  void roundtrip_cycleBatches() {

    PgSnapshot snap =
        new PgSnapshot(
            "slot-3",
            "kg_cyc1",
            Map.of(),
            Map.of(),
            List.of(),
            "-- ddl",
            List.of(
                new FkCycleBatch(
                    List.of("a", "b"),
                    false,
                    List.of(
                        new FkConstraint(
                            "a", "a_b_fkey", "FOREIGN KEY (b_id) REFERENCES b(id) DEFERRABLE"),
                        new FkConstraint(
                            "b", "b_a_fkey", "FOREIGN KEY (a_id) REFERENCES a(id)")))));
    assertThat(PgSnapshotCodec.decode(PgSnapshotCodec.encode(snap))).isEqualTo(snap);
  }

  @Test
  void decode_legacyPayload_tableDdlsIgnored_schemaDdlNull() {
    String legacyJson =
        """
        {"slotId":"slot-old","schema":"kg_legacy01",
         "tableDumps":{"t":"id,name\\n1,alpha\\n"},
         "sequences":{"s":{"lastValue":42,"isCalled":true}},
         "insertOrder":["t"],
         "tableDdls":{"t":"CREATE TABLE \\"t\\" (\\"id\\" integer NOT NULL)"},
         "cycleBatches":null}
        """;
    PgSnapshot decoded = PgSnapshotCodec.decode(legacyJson.getBytes(StandardCharsets.UTF_8));

    assertThat(decoded.slotId()).isEqualTo("slot-old");
    assertThat(decoded.schema()).isEqualTo("kg_legacy01");
    assertThat(decoded.tableDumps()).containsEntry("t", "id,name\n1,alpha\n");
    assertThat(decoded.sequences()).containsEntry("s", new PgSequenceState(42L, true));
    assertThat(decoded.insertOrder()).containsExactly("t");
    assertThat(decoded.schemaDdl()).as("legacy format has no schemaDdl").isNull();
    assertThat(decoded.cycleBatches()).isNull();
  }

  @Test
  void decode_unknownKeyOtherThanTableDdls_failFast() {
    String bogusJson =
        """
        {"slotId":"slot-bogus","schema":"kg_bogus01",
         "tableDumps":{},"sequences":{},"insertOrder":[],
         "schemaDdl":null,"cycleBatches":null,
         "bogusKey":1}
        """;
    assertThatThrownBy(() -> PgSnapshotCodec.decode(bogusJson.getBytes(StandardCharsets.UTF_8)))
        .isInstanceOf(JacksonException.class)
        .hasMessageContaining("bogusKey");
  }

  @Test
  void decode_garbagePayload_failFast() {

    assertThatThrownBy(() -> PgSnapshotCodec.decode(new byte[] {1, 2, 3}))
        .isInstanceOf(JacksonException.class);
  }
}
