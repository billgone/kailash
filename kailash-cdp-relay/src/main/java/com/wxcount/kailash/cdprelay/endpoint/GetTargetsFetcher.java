/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.endpoint;

import java.util.List;
import tools.jackson.databind.JsonNode;

@FunctionalInterface
public interface GetTargetsFetcher {

  List<JsonNode> fetch(String browserWsUrl);
}
