/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg.driver;

import com.wxcount.kailash.sdk.dto.InstanceHandle;

@FunctionalInterface
public interface SchemaDdlSource {

  String dump(InstanceHandle instance, String schema, int serverMajor, String slotRole);
}
