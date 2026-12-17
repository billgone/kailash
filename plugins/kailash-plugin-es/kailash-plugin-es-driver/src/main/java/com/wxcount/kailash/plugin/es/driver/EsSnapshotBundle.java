/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.es.driver;

import java.util.List;
import tools.jackson.databind.JsonNode;

public record EsSnapshotBundle(String slotId, JsonNode indexConfig, List<EsSnapshotDoc> docs) {}
