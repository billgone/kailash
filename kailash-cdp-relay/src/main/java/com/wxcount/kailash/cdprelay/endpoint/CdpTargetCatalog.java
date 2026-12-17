/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.endpoint;

import java.util.List;
import tools.jackson.databind.JsonNode;

public final class CdpTargetCatalog {

  private final UpstreamJsonClient jsonClient;
  private final GetTargetsFetcher fetcher;

  public CdpTargetCatalog(UpstreamJsonClient jsonClient, GetTargetsFetcher fetcher) {
    this.jsonClient = jsonClient;
    this.fetcher = fetcher;
  }

  public List<JsonNode> slotTargets(String chromeHttpBase, String contextId) {
    String browserWsUrl = jsonClient.browserWsUrl(chromeHttpBase);
    return fetcher.fetch(browserWsUrl).stream()
        .filter(targetInfo -> contextId.equals(targetInfo.path("browserContextId").asString(null)))
        .toList();
  }
}
