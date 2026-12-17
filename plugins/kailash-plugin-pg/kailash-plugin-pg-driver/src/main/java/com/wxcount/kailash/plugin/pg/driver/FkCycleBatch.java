/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg.driver;

import java.util.List;

public record FkCycleBatch(
    List<String> tables, boolean constraintsDeferrable, List<FkConstraint> constraints) {}
