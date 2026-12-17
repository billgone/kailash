/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql.driver;

import com.wxcount.kailash.sdk.dto.SeedRequest;

public interface SeedConnectionFactory {
  java.sql.Connection connect(SeedRequest req) throws java.sql.SQLException;
}
