/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql.driver;

import java.util.List;
import java.util.Map;

public record MysqlSnapshot(
    String slotId,
    String database,
    List<String> insertOrder,
    Map<String, TableDump> tables,
    Map<String, Long> autoIncrements,
    Map<String, String> tableDdls,
    String schemaDdl) {}
