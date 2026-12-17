/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.endpoint;

import com.wxcount.kailash.cdprelay.core.Json;
import com.wxcount.kailash.cdprelay.seam.RelayAuthorizer.SlotView;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

@Slf4j
@RestController
public final class CdpDiscoveryController {

  private final RelaySeams seams;
  private final UpstreamJsonClient upstreamJson;
  private final CdpTargetCatalog targetCatalog;

  public CdpDiscoveryController(
      RelaySeams seams, UpstreamJsonClient upstreamJson, CdpTargetCatalog targetCatalog) {
    this.seams = seams;
    this.upstreamJson = upstreamJson;
    this.targetCatalog = targetCatalog;
  }

  @GetMapping("/api/slots/{slotId}/cdp/json/version")
  public ResponseEntity<JsonNode> version(
      @PathVariable String slotId, @RequestHeader(HttpHeaders.HOST) String host) {
    SlotView slot = seams.authorize(slotId);
    try {
      JsonNode upstream = upstreamJson.get(slot.chromeHttpBase() + "/json/version");
      if (!(upstream instanceof ObjectNode upstreamVersion)) {
        throw new ChromeUpstreamException(
            "upstream /json/version is not a JSON object", slot.chromeHttpBase(), null);
      }
      ObjectNode rewritten = upstreamVersion.deepCopy();
      String wsDebuggerUrl = upstreamVersion.path("webSocketDebuggerUrl").asString(null);
      if (wsDebuggerUrl == null) {

        throw new ChromeUpstreamException(
            "upstream /json/version missing webSocketDebuggerUrl", slot.chromeHttpBase(), null);
      }
      rewritten.put("webSocketDebuggerUrl", browserBridgeUrl(host, slotId));
      return ResponseEntity.ok(rewritten);
    } catch (ChromeUpstreamException e) {
      log.warn(
          "[cdp-relay] /json/version upstream failure: slotId={} {} ({})",
          slotId,
          e.getMessage(),
          e.detail(),
          e);
      return badGateway(e.getMessage());
    }
  }

  @GetMapping("/api/slots/{slotId}/cdp/json/list")
  public ResponseEntity<JsonNode> list(
      @PathVariable String slotId, @RequestHeader(HttpHeaders.HOST) String host) {
    SlotView slot = seams.authorize(slotId);
    try {
      ArrayNode items = Json.MAPPER.createArrayNode();
      for (JsonNode targetInfo :
          targetCatalog.slotTargets(slot.chromeHttpBase(), slot.contextId())) {
        String targetId = targetInfo.path("targetId").asString(null);
        if (targetId == null) {
          if (log.isDebugEnabled()) {
            log.debug(
                "[cdp-relay] list item without targetId skipped: slotId={} item={}",
                slotId,
                targetInfo);
          }
          continue;
        }
        ObjectNode item = items.addObject();
        item.put("id", targetId);
        item.put("title", targetInfo.path("title").asString(null));
        item.put("type", targetInfo.path("type").asString(null));
        String pageUrl = pageBridgeUrl(host, slotId, targetId);
        item.put("url", pageUrl);
        item.put("webSocketDebuggerUrl", pageUrl);
      }
      return ResponseEntity.ok(items);
    } catch (ChromeUpstreamException e) {
      log.warn(
          "[cdp-relay] /json/list upstream failure: slotId={} {} ({})",
          slotId,
          e.getMessage(),
          e.detail(),
          e);
      return badGateway(e.getMessage());
    }
  }

  private static String browserBridgeUrl(String host, String slotId) {
    return "ws://" + host + "/api/slots/" + slotId + "/cdp";
  }

  private static String pageBridgeUrl(String host, String slotId, String targetId) {
    return "ws://" + host + "/api/slots/" + slotId + "/cdp?targetId=" + targetId;
  }

  private static ResponseEntity<JsonNode> badGateway(String message) {
    ObjectNode body = Json.MAPPER.createObjectNode();
    body.put("error", message);
    return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(body);
  }
}
