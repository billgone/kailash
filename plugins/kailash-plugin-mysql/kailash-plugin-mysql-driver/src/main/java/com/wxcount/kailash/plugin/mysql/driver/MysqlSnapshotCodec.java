/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql.driver;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Time;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.ObjectMapper;

public final class MysqlSnapshotCodec {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private static final String TAG_NULL = "NULL";
  private static final String TAG_BOOLEAN = "BOOLEAN";
  private static final String TAG_SHORT = "SHORT";
  private static final String TAG_INTEGER = "INTEGER";
  private static final String TAG_LONG = "LONG";
  private static final String TAG_BIGDECIMAL = "BIGDECIMAL";
  private static final String TAG_FLOAT = "FLOAT";
  private static final String TAG_DOUBLE = "DOUBLE";
  private static final String TAG_STRING = "STRING";
  private static final String TAG_BYTES = "BYTES";
  private static final String TAG_DATE = "DATE";
  private static final String TAG_TIME = "TIME";
  private static final String TAG_TIMESTAMP = "TIMESTAMP";
  private static final String TAG_LOCALDATE = "LOCALDATE";
  private static final String TAG_LOCALTIME = "LOCALTIME";
  private static final String TAG_LOCALDATETIME = "LOCALDATETIME";

  private record TypedValue(String type, String value) {}

  private record RowDump(List<String> columns, List<List<TypedValue>> rows) {}

  private record Payload(
      String slotId,
      String database,
      List<String> insertOrder,
      Map<String, RowDump> tables,
      Map<String, Long> autoIncrements,
      Map<String, String> tableDdls,
      String schemaDdl) {}

  private MysqlSnapshotCodec() {}

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  public static byte[] encode(MysqlSnapshot snap) {
    Map<String, RowDump> tables = new LinkedHashMap<>(snap.tables().size());
    for (Map.Entry<String, TableDump> entry : snap.tables().entrySet()) {
      TableDump dump = entry.getValue();
      List<List<TypedValue>> rows = new ArrayList<>(dump.rows().size());
      for (List<Object> row : dump.rows()) {
        List<TypedValue> typedRow = new ArrayList<>(row.size());
        for (Object cell : row) {
          typedRow.add(toTypedValue(cell));
        }
        rows.add(typedRow);
      }
      tables.put(entry.getKey(), new RowDump(dump.columns(), rows));
    }
    Payload payload =
        new Payload(
            snap.slotId(),
            snap.database(),
            snap.insertOrder(),
            tables,
            snap.autoIncrements(),
            snap.tableDdls(),
            snap.schemaDdl());
    return MAPPER.writeValueAsBytes(payload);
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  public static MysqlSnapshot decode(byte[] payload) {
    Payload decoded = MAPPER.readValue(payload, Payload.class);
    Map<String, TableDump> tables = new LinkedHashMap<>(decoded.tables().size());
    for (Map.Entry<String, RowDump> entry : decoded.tables().entrySet()) {
      RowDump rowDump = entry.getValue();
      List<List<Object>> rows = new ArrayList<>(rowDump.rows().size());
      for (List<TypedValue> typedRow : rowDump.rows()) {
        List<Object> row = new ArrayList<>(typedRow.size());
        for (TypedValue cell : typedRow) {
          row.add(fromTypedValue(cell));
        }
        rows.add(row);
      }
      tables.put(entry.getKey(), new TableDump(rowDump.columns(), rows));
    }
    return new MysqlSnapshot(
        decoded.slotId(),
        decoded.database(),
        decoded.insertOrder(),
        tables,
        decoded.autoIncrements(),
        decoded.tableDdls(),
        decoded.schemaDdl());
  }

  private static TypedValue toTypedValue(Object v) {
    if (v == null) {
      return new TypedValue(TAG_NULL, null);
    }

    return switch (v) {
      case Boolean b -> new TypedValue(TAG_BOOLEAN, b.toString());
      case Short s -> new TypedValue(TAG_SHORT, s.toString());
      case Integer i -> new TypedValue(TAG_INTEGER, i.toString());
      case Long l -> new TypedValue(TAG_LONG, l.toString());
      case BigDecimal d -> new TypedValue(TAG_BIGDECIMAL, d.toPlainString());
      case Float f -> new TypedValue(TAG_FLOAT, f.toString());
      case Double d -> new TypedValue(TAG_DOUBLE, d.toString());
      case String s -> new TypedValue(TAG_STRING, s);
      case byte[] bytes -> new TypedValue(TAG_BYTES, Base64.getEncoder().encodeToString(bytes));
      case Date d -> new TypedValue(TAG_DATE, d.toLocalDate().toString());
      case Time t -> new TypedValue(TAG_TIME, t.toLocalTime().toString());
      case Timestamp t -> new TypedValue(TAG_TIMESTAMP, t.toLocalDateTime().toString());
      case LocalDate d -> new TypedValue(TAG_LOCALDATE, d.toString());
      case LocalTime t -> new TypedValue(TAG_LOCALTIME, t.toString());
      case LocalDateTime t -> new TypedValue(TAG_LOCALDATETIME, t.toString());
      default ->
          throw new InternalErrorException(
              SystemErrorCode.ILLEGAL_STATE,
              "unsupported JDBC type in snapshot: " + v.getClass().getName());
    };
  }

  private static Object fromTypedValue(TypedValue tv) {
    return switch (tv.type()) {
      case TAG_NULL -> null;
      case TAG_BOOLEAN -> Boolean.valueOf(tv.value());
      case TAG_SHORT -> Short.valueOf(tv.value());
      case TAG_INTEGER -> Integer.valueOf(tv.value());
      case TAG_LONG -> Long.valueOf(tv.value());
      case TAG_BIGDECIMAL -> new BigDecimal(tv.value());
      case TAG_FLOAT -> Float.valueOf(tv.value());
      case TAG_DOUBLE -> Double.valueOf(tv.value());
      case TAG_STRING -> tv.value();
      case TAG_BYTES -> Base64.getDecoder().decode(tv.value());
      case TAG_DATE -> Date.valueOf(LocalDate.parse(tv.value()));
      case TAG_TIME -> Time.valueOf(LocalTime.parse(tv.value()));
      case TAG_TIMESTAMP -> Timestamp.valueOf(LocalDateTime.parse(tv.value()));
      case TAG_LOCALDATE -> LocalDate.parse(tv.value());
      case TAG_LOCALTIME -> LocalTime.parse(tv.value());
      case TAG_LOCALDATETIME -> LocalDateTime.parse(tv.value());
      default ->
          throw new InternalErrorException(
              SystemErrorCode.ILLEGAL_STATE, "unknown type tag in snapshot payload: " + tv.type());
    };
  }
}
