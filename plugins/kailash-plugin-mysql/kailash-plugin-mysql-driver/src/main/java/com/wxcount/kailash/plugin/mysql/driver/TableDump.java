/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql.driver;

import java.util.List;

public record TableDump(List<String> columns, List<List<Object>> rows) {}
