/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.core;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.relay.CdpFrame;
import com.wxcount.kailash.sdk.relay.CdpRelayHooks;
import com.wxcount.kailash.sdk.relay.CommandDecision;
import com.wxcount.kailash.sdk.relay.EventDecision;
import com.wxcount.kailash.sdk.relay.SlotRewriteContext;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

@Slf4j
public final class RewritePipeline {

  @SuppressWarnings("PMD.UseUnderscoresInNumericLiterals")
  static final int REJECT_ERROR_CODE = -32000;

  private static final String METHOD_SET_AUTO_ATTACH = "Target.setAutoAttach";
  private static final String METHOD_ATTACHED = "Target.attachedToTarget";
  private static final String METHOD_TARGET_DESTROYED = "Target.targetDestroyed";
  private static final String METHOD_DETACHED = "Target.detachedFromTarget";
  private static final String METHOD_DETACH = "Target.detachFromTarget";
  private static final String METHOD_GET_TARGETS = "Target.getTargets";
  private static final String METHOD_BROWSER_CLOSE = "Browser.close";

  private final CdpRelayHooks hooks;

  public RewritePipeline(CdpRelayHooks hooks) {
    this.hooks = hooks;
  }

  public DownstreamVerdict handleCommand(CdpFrame frame, ConnState state) {
    CommandDecision decision = hooks.rewriteCommand(frame, state);
    if (METHOD_SET_AUTO_ATTACH.equals(frame.method()) && frame.sessionId() == null) {

      decision = CommandDecision.synthesize(Json.MAPPER.createObjectNode());
    }
    boolean closeDownstreamAfterSend =
        decision.action() == CommandDecision.Action.SYNTHESIZE
            && METHOD_BROWSER_CLOSE.equals(frame.method());
    if (log.isDebugEnabled()) {
      log.debug(
          "[cdp-pipeline] command slotId={} id={} method={} -> {} closeDownstream={}",
          state.slotId(),
          frame.id(),
          frame.method(),
          decision.action(),
          closeDownstreamAfterSend);
    }
    return switch (decision.action()) {
      case PASS_THROUGH -> new DownstreamVerdict(true, frame.raw(), null, false);
      case PASS_WITH_REWRITE ->
          new DownstreamVerdict(true, rewrittenCommand(frame, decision), null, false);
      case SYNTHESIZE ->
          new DownstreamVerdict(
              false, null, synthesizedResponse(frame, decision), closeDownstreamAfterSend);
      case REJECT -> new DownstreamVerdict(false, null, rejectedResponse(frame, decision), false);
    };
  }

  public UpstreamVerdict handleUpstream(
      JsonNode frame, String methodOfPendingCommand, ConnState state) {
    CdpFrame cdp = new CdpFrame(frame);
    if (cdp.isCommand()) {
      if (METHOD_GET_TARGETS.equals(methodOfPendingCommand)) {
        return new UpstreamVerdict(true, filteredGetTargets(frame, state), List.of());
      }
      return new UpstreamVerdict(true, frame, List.of());
    }
    if (METHOD_ATTACHED.equals(cdp.method())) {
      hooks.rewriteEvent(cdp, state);
      return attachedToTargetVerdict(cdp, state);
    }
    EventDecision decision = hooks.rewriteEvent(cdp, state);
    String method = cdp.method();
    if (METHOD_TARGET_DESTROYED.equals(method)) {
      revokeTarget(cdp.params().path("targetId").asString(null), state);
    } else if (METHOD_DETACHED.equals(method)) {
      revokeSession(cdp.params().path("sessionId").asString(null), state);
    } else {
      String sessionId = cdp.sessionId();
      if (sessionId != null && !state.allowedSessionIds().contains(sessionId)) {
        log.info(
            "[cdp-pipeline] drop page event outside session allowlist: slotId={} method={} sessionId={}",
            state.slotId(),
            method,
            sessionId);
        return new UpstreamVerdict(false, null, List.of());
      }
    }
    return applyEventDecision(frame, decision);
  }

  private UpstreamVerdict attachedToTargetVerdict(CdpFrame event, ConnState state) {
    JsonNode params = event.params();
    String sessionId = params.path("sessionId").asString(null);
    String targetId = params.path("targetInfo").path("targetId").asString(null);
    String contextId = params.path("targetInfo").path("browserContextId").asString(null);
    if (contextId != null && contextId.equals(state.contextId())) {
      if (targetId != null) {
        state.allowTarget(targetId);
      }
      if (sessionId != null) {
        state.allowSession(sessionId);
      }
      log.info(
          "[cdp-pipeline] allow target: slotId={} targetId={} sessionId={}",
          state.slotId(),
          targetId,
          sessionId);
      return new UpstreamVerdict(true, event.raw(), List.of());
    }
    log.info(
        "[cdp-pipeline] detach foreign target: slotId={} targetId={} sessionId={} contextId={}",
        state.slotId(),
        targetId,
        sessionId,
        contextId);
    if (sessionId == null) {
      log.warn(
          "[cdp-pipeline] foreign attachedToTarget without sessionId, cannot detach: slotId={}",
          state.slotId());
      return new UpstreamVerdict(false, null, List.of());
    }
    ObjectNode detach = Json.MAPPER.createObjectNode();
    detach.put("method", METHOD_DETACH);
    ObjectNode detachParams = Json.MAPPER.createObjectNode();
    detachParams.put("sessionId", sessionId);
    detach.set("params", detachParams);
    return new UpstreamVerdict(false, null, List.of(detach));
  }

  private UpstreamVerdict applyEventDecision(JsonNode frame, EventDecision decision) {
    return switch (decision.action()) {
      case FORWARD -> new UpstreamVerdict(true, frame, List.of());
      case FORWARD_WITH_REWRITE ->
          new UpstreamVerdict(true, rewrittenEvent(frame, decision), List.of());
      case DROP -> new UpstreamVerdict(false, null, List.of());
    };
  }

  private JsonNode filteredGetTargets(JsonNode frame, ConnState state) {
    JsonNode targetInfos = frame.path("result").path("targetInfos");
    if (!(frame instanceof ObjectNode) || !targetInfos.isArray()) {
      return frame;
    }
    ObjectNode rewritten = ((ObjectNode) frame).deepCopy();
    ArrayNode filtered = Json.MAPPER.createArrayNode();
    for (JsonNode targetInfo : targetInfos) {
      if (state.contextId().equals(targetInfo.path("browserContextId").asString(null))) {
        filtered.add(targetInfo.deepCopy());
      }
    }
    ((ObjectNode) rewritten.path("result")).set("targetInfos", filtered);
    return rewritten;
  }

  private JsonNode rewrittenCommand(CdpFrame frame, CommandDecision decision) {
    if (!(frame.raw() instanceof ObjectNode object)) {
      throw new BadRequestException(
          SystemErrorCode.INVALID_ARGUMENT,
          "CDP command frame must be a JSON object: " + frame.raw());
    }
    ObjectNode rewritten = object.deepCopy();
    rewritten.set("params", decision.rewrittenParams().deepCopy());
    return rewritten;
  }

  private JsonNode rewrittenEvent(JsonNode frame, EventDecision decision) {
    if (!(frame instanceof ObjectNode object)) {
      throw new BadRequestException(
          SystemErrorCode.INVALID_ARGUMENT, "CDP event frame must be a JSON object: " + frame);
    }
    ObjectNode rewritten = object.deepCopy();
    rewritten.set("params", decision.rewrittenParams().deepCopy());
    return rewritten;
  }

  private ObjectNode synthesizedResponse(CdpFrame frame, CommandDecision decision) {
    ObjectNode response = Json.MAPPER.createObjectNode();
    response.put("id", frame.id());
    response.set("result", decision.synthesizedResult().deepCopy());
    return response;
  }

  private ObjectNode rejectedResponse(CdpFrame frame, CommandDecision decision) {
    ObjectNode response = Json.MAPPER.createObjectNode();
    response.put("id", frame.id());
    ObjectNode error = Json.MAPPER.createObjectNode();
    error.put("code", REJECT_ERROR_CODE);
    error.put("message", decision.errorMessage());
    response.set("error", error);
    return response;
  }

  private void revokeTarget(String targetId, ConnState state) {
    if (targetId == null) {
      return;
    }
    state.revokeTarget(targetId);
    log.info("[cdp-pipeline] revoke target: slotId={} targetId={}", state.slotId(), targetId);
  }

  private void revokeSession(String sessionId, ConnState state) {
    if (sessionId == null) {
      return;
    }
    state.revokeSession(sessionId);
    log.info("[cdp-pipeline] revoke session: slotId={} sessionId={}", state.slotId(), sessionId);
  }

  public interface ConnState extends SlotRewriteContext {

    void allowTarget(String targetId);

    void allowSession(String sessionId);

    void revokeTarget(String targetId);

    void revokeSession(String sessionId);
  }

  public record DownstreamVerdict(
      boolean toUpstream,
      JsonNode upstreamFrame,
      ObjectNode clientResponse,
      boolean closeDownstreamAfterSend) {}

  public record UpstreamVerdict(
      boolean toDownstream, JsonNode downstreamFrame, List<JsonNode> ownCommands) {}
}
