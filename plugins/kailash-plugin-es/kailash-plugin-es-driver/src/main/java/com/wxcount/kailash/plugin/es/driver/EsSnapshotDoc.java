/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.es.driver;

import java.util.Map;

public record EsSnapshotDoc(String id, Map<String, Object> source) {}
