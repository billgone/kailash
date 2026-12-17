/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg.driver;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;
import java.util.Map;

@JsonIgnoreProperties("tableDdls")
public record PgSnapshot(
    String slotId,
    String schema,
    Map<String, String> tableDumps,
    Map<String, PgSequenceState> sequences,
    List<String> insertOrder,
    String schemaDdl,
    List<FkCycleBatch> cycleBatches) {

  public PgSnapshot(
      String slotId,
      String schema,
      Map<String, String> tableDumps,
      Map<String, PgSequenceState> sequences,
      List<String> insertOrder) {
    this(slotId, schema, tableDumps, sequences, insertOrder, null, null);
  }

  public PgSnapshot(
      String slotId,
      String schema,
      Map<String, String> tableDumps,
      Map<String, PgSequenceState> sequences,
      List<String> insertOrder,
      String schemaDdl) {
    this(slotId, schema, tableDumps, sequences, insertOrder, schemaDdl, null);
  }
}
