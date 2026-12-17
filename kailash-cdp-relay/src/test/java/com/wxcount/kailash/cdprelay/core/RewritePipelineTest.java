/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.core;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.relay.CdpFrame;
import com.wxcount.kailash.sdk.relay.CdpRelayHooks;
import com.wxcount.kailash.sdk.relay.CommandDecision;
import com.wxcount.kailash.sdk.relay.EventDecision;
import com.wxcount.kailash.sdk.relay.SlotRewriteContext;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import static org.assertj.core.api.Assertions.assertThat;

class RewritePipelineTest {

  private static final String OWN_CONTEXT = "ctx-own";
  private static final String FOREIGN_CONTEXT = "ctx-foreign";

  private final RecordingHooks hooks = new RecordingHooks();
  private final RewritePipeline pipeline = new RewritePipeline(hooks);
  private final TestState state = new TestState();

  @Test
  @DisplayName(
      "① root-level setAutoAttach (no sessionId): mechanism overrides hooks to SYNTHESIZE"
          + " empty result even on pass-through")
  void setAutoAttachRoot_overridesHooksToSynthesize() {
    hooks.commandDecision = CommandDecision.passThrough();
    JsonNode command =
        json(
            "{\"id\":5,\"method\":\"Target.setAutoAttach\","
                + "\"params\":{\"autoAttach\":true,\"waitForDebuggerOnStart\":true,\"flatten\":true}}");

    RewritePipeline.DownstreamVerdict verdict =
        pipeline.handleCommand(new CdpFrame(command), state);

    assertThat(hooks.commandMethods).containsExactly("Target.setAutoAttach");
    assertThat(verdict.toUpstream()).isFalse();
    assertThat(verdict.upstreamFrame()).isNull();
    assertThat(verdict.clientResponse()).isNotNull();
    assertThat(verdict.clientResponse().path("id").asLong()).isEqualTo(5L);
    assertThat(verdict.clientResponse().path("result")).isEqualTo(json("{}"));
  }

  @Test
  @DisplayName(
      "② setAutoAttach with sessionId: hooks pass-through takes effect (session scope ="
          + " sub-targets of this slot, no privilege surface)")
  void setAutoAttachWithSessionId_passesThrough() {
    hooks.commandDecision = CommandDecision.passThrough();
    JsonNode command =
        json(
            "{\"id\":6,\"method\":\"Target.setAutoAttach\",\"sessionId\":\"S1\","
                + "\"params\":{\"autoAttach\":true}}");

    RewritePipeline.DownstreamVerdict verdict =
        pipeline.handleCommand(new CdpFrame(command), state);

    assertThat(verdict.toUpstream()).isTrue();
    assertThat(verdict.upstreamFrame()).isSameAs(command);
    assertThat(verdict.clientResponse()).isNull();
  }

  @Test
  @DisplayName(
      "③ own attachedToTarget (browserContextId matches this slot): allow both sets +"
          + " forward as-is (zero synthesis, pause semantics kept)")
  void ownAttachedToTarget_allowsAndForwards() {
    hooks.eventDecision = EventDecision.forward();
    JsonNode event =
        json(
            "{\"method\":\"Target.attachedToTarget\",\"params\":{\"sessionId\":\"S1\","
                + "\"targetInfo\":{\"targetId\":\"T1\",\"browserContextId\":\""
                + OWN_CONTEXT
                + "\"}}}");

    RewritePipeline.UpstreamVerdict verdict = pipeline.handleUpstream(event, null, state);

    assertThat(verdict.toDownstream()).isTrue();
    assertThat(verdict.downstreamFrame()).isSameAs(event);
    assertThat(verdict.ownCommands()).isEmpty();
    assertThat(state.targets).containsExactly("T1");
    assertThat(state.sessions).containsExactly("S1");
  }

  @Test
  @DisplayName(
      "④ foreign attachedToTarget: not forwarded even when hooks say forward (mechanism"
          + " wins), ownCommands add detachFromTarget")
  void foreignAttachedToTarget_detachesWithoutForwarding() {
    hooks.eventDecision = EventDecision.forward();
    JsonNode event =
        json(
            "{\"method\":\"Target.attachedToTarget\",\"params\":{\"sessionId\":\"SF\","
                + "\"targetInfo\":{\"targetId\":\"TF\",\"browserContextId\":\""
                + FOREIGN_CONTEXT
                + "\"}}}");

    RewritePipeline.UpstreamVerdict verdict = pipeline.handleUpstream(event, null, state);

    assertThat(hooks.eventMethods).containsExactly("Target.attachedToTarget");
    assertThat(verdict.toDownstream()).isFalse();
    assertThat(verdict.downstreamFrame()).isNull();
    assertThat(state.targets).isEmpty();
    assertThat(state.sessions).isEmpty();
    assertThat(verdict.ownCommands()).hasSize(1);
    assertThat(verdict.ownCommands().get(0).path("method").asString())
        .isEqualTo("Target.detachFromTarget");
    assertThat(verdict.ownCommands().get(0).path("params").path("sessionId").asString())
        .isEqualTo("SF");
  }

  @Test
  @DisplayName(
      "④b attachedToTarget missing browserContextId: fail-closed treated as foreign (no"
          + " forward + detach)")
  void attachedToTargetMissingContextId_failClosed() {
    hooks.eventDecision = EventDecision.forward();
    JsonNode event =
        json(
            "{\"method\":\"Target.attachedToTarget\",\"params\":{\"sessionId\":\"SM\","
                + "\"targetInfo\":{\"targetId\":\"TM\"}}}");

    RewritePipeline.UpstreamVerdict verdict = pipeline.handleUpstream(event, null, state);

    assertThat(verdict.toDownstream()).isFalse();
    assertThat(state.targets).isEmpty();
    assertThat(state.sessions).isEmpty();
    assertThat(verdict.ownCommands()).hasSize(1);
    assertThat(verdict.ownCommands().get(0).path("method").asString())
        .isEqualTo("Target.detachFromTarget");
    assertThat(verdict.ownCommands().get(0).path("params").path("sessionId").asString())
        .isEqualTo("SM");
  }

  @Test
  @DisplayName(
      "⑤ targetDestroyed (own target): revoke from allow sets, hooks decide forwarding"
          + " (stub forward → FORWARD)")
  void targetDestroyedOwn_revokesAndForwards() {
    state.targets.add("T1");
    hooks.eventDecision = EventDecision.forward();
    JsonNode event =
        json("{\"method\":\"Target.targetDestroyed\",\"params\":{\"targetId\":\"T1\"}}");

    RewritePipeline.UpstreamVerdict verdict = pipeline.handleUpstream(event, null, state);

    assertThat(state.targets).doesNotContain("T1");
    assertThat(verdict.toDownstream()).isTrue();
    assertThat(verdict.downstreamFrame()).isSameAs(event);
  }

  @Test
  @DisplayName(
      "⑤b detachedFromTarget: revokes the session, hooks decide forwarding (stub drop →" + " DROP)")
  void detachedFromTarget_revokesSessionAndHooksDecide() {
    state.sessions.add("S1");
    hooks.eventDecision = EventDecision.drop();
    JsonNode event =
        json("{\"method\":\"Target.detachedFromTarget\",\"params\":{\"sessionId\":\"S1\"}}");

    RewritePipeline.UpstreamVerdict verdict = pipeline.handleUpstream(event, null, state);

    assertThat(state.sessions).doesNotContain("S1");
    assertThat(verdict.toDownstream()).isFalse();
  }

  @Test
  @DisplayName(
      "⑥ foreign targetCreated: hooks layer-2 list decision DROP → pipeline does not"
          + " forward (hooks-driven; the pipeline has no built-in filter for it)")
  void foreignTargetCreated_hooksDropNotForwarded() {
    hooks.eventDecision = EventDecision.drop();
    JsonNode event =
        json(
            "{\"method\":\"Target.targetCreated\",\"params\":{\"targetInfo\":"
                + "{\"targetId\":\"TF2\",\"browserContextId\":\""
                + FOREIGN_CONTEXT
                + "\"}}}");

    RewritePipeline.UpstreamVerdict verdict = pipeline.handleUpstream(event, null, state);

    assertThat(hooks.eventMethods).containsExactly("Target.targetCreated");
    assertThat(verdict.toDownstream()).isFalse();
    assertThat(verdict.ownCommands()).isEmpty();
  }

  @Test
  @DisplayName(
      "⑦ page event sessionId whitelist: inside the set forwarded; outside dropped even"
          + " when hooks say forward")
  void pageEventSessionWhitelist_insideForwardedOutsideDropped() {
    state.sessions.add("S1");
    hooks.eventDecision = EventDecision.forward();

    JsonNode inside =
        json("{\"method\":\"Runtime.consoleAPICalled\",\"sessionId\":\"S1\",\"params\":{}}");
    assertThat(pipeline.handleUpstream(inside, null, state).toDownstream()).isTrue();

    JsonNode outside =
        json("{\"method\":\"Runtime.consoleAPICalled\",\"sessionId\":\"SX\",\"params\":{}}");
    RewritePipeline.UpstreamVerdict verdict = pipeline.handleUpstream(outside, null, state);

    assertThat(verdict.toDownstream()).isFalse();
    assertThat(verdict.ownCommands()).isEmpty();

    assertThat(hooks.eventMethods)
        .containsExactly("Runtime.consoleAPICalled", "Runtime.consoleAPICalled");
  }

  @Test
  @DisplayName(
      "⑧ hooks PASS_WITH_REWRITE: params replaced, id/method kept (defensive copy leaves"
          + " the original frame untouched)")
  void hooksRewrite_replacesParamsKeepsId() {
    hooks.commandDecision =
        CommandDecision.passWithRewrite(
            json("{\"url\":\"about:blank\",\"browserContextId\":\"" + OWN_CONTEXT + "\"}"));
    JsonNode command =
        json("{\"id\":9,\"method\":\"Target.createTarget\",\"params\":{\"url\":\"about:blank\"}}");

    RewritePipeline.DownstreamVerdict verdict =
        pipeline.handleCommand(new CdpFrame(command), state);

    assertThat(verdict.toUpstream()).isTrue();
    JsonNode upstream = verdict.upstreamFrame();
    assertThat(upstream).isNotSameAs(command);
    assertThat(upstream.path("id").asLong()).isEqualTo(9L);
    assertThat(upstream.path("method").asString()).isEqualTo("Target.createTarget");
    assertThat(upstream.path("params").path("browserContextId").asString()).isEqualTo(OWN_CONTEXT);
  }

  @Test
  @DisplayName(
      "⑨ hooks SYNTHESIZE: clientResponse carries the original downstream id, the result"
          + " node held by hooks is not mutated")
  void hooksSynthesize_clientResponseCarriesOriginalId() {
    ObjectNode result = (ObjectNode) json("{\"browserContextId\":\"" + OWN_CONTEXT + "\"}");
    hooks.commandDecision = CommandDecision.synthesize(result);
    JsonNode command = json("{\"id\":11,\"method\":\"Target.createBrowserContext\"}");

    RewritePipeline.DownstreamVerdict verdict =
        pipeline.handleCommand(new CdpFrame(command), state);

    assertThat(verdict.toUpstream()).isFalse();
    assertThat(verdict.upstreamFrame()).isNull();
    assertThat(verdict.clientResponse().path("id").asLong()).isEqualTo(11L);
    assertThat(verdict.clientResponse().path("result").path("browserContextId").asString())
        .isEqualTo(OWN_CONTEXT);
    assertThat(result.has("id")).isFalse();
  }

  @Test
  @DisplayName(
      "⑩ command response (frame with id): passed through without hooks;"
          + " methodOfPendingCommand transition parameter does not change behavior")
  void commandResponse_passedThroughWithoutHooks() {
    JsonNode response = json("{\"id\":12,\"result\":{\"targetId\":\"T1\"}}");

    RewritePipeline.UpstreamVerdict withMethod =
        pipeline.handleUpstream(response, "Target.createTarget", state);
    RewritePipeline.UpstreamVerdict noMethod =
        pipeline.handleUpstream(json("{\"id\":12,\"result\":{\"targetId\":\"T1\"}}"), null, state);

    assertThat(withMethod.toDownstream()).isTrue();
    assertThat(withMethod.downstreamFrame()).isSameAs(response);
    assertThat(withMethod.ownCommands()).isEmpty();
    assertThat(noMethod.toDownstream()).isTrue();
    assertThat(noMethod.downstreamFrame().path("result").path("targetId").asString())
        .isEqualTo("T1");
    assertThat(hooks.commandMethods).isEmpty();
    assertThat(hooks.eventMethods).isEmpty();
  }

  @Test
  @DisplayName(
      "⑪ hooks REJECT: synthesizes a chrome-style error response (id +"
          + " error.code/message), not sent upstream")
  void hooksReject_synthesizesChromeStyleError() {
    hooks.commandDecision = CommandDecision.reject("target not in slot allowlist");
    JsonNode command = json("{\"id\":13,\"method\":\"Target.attachToBrowserTarget\"}");

    RewritePipeline.DownstreamVerdict verdict =
        pipeline.handleCommand(new CdpFrame(command), state);

    assertThat(verdict.toUpstream()).isFalse();
    assertThat(verdict.clientResponse().path("id").asLong()).isEqualTo(13L);
    assertThat(verdict.clientResponse().path("error").path("code").asInt())
        .isEqualTo(RewritePipeline.REJECT_ERROR_CODE);
    assertThat(verdict.clientResponse().path("error").path("message").asString())
        .isEqualTo("target not in slot allowlist");
  }

  @Test
  @DisplayName(
      "⑫ event FORWARD_WITH_REWRITE: params replaced then forwarded, method/sessionId unchanged")
  void eventRewrite_replacesParamsForwards() {
    state.sessions.add("S1");
    hooks.eventDecision = EventDecision.forwardWithRewrite(json("{\"value\":42}"));
    JsonNode event =
        json("{\"method\":\"Runtime.evaluate\",\"sessionId\":\"S1\",\"params\":{\"value\":0}}");

    RewritePipeline.UpstreamVerdict verdict = pipeline.handleUpstream(event, null, state);

    assertThat(verdict.toDownstream()).isTrue();
    assertThat(verdict.downstreamFrame()).isNotSameAs(event);
    assertThat(verdict.downstreamFrame().path("method").asString()).isEqualTo("Runtime.evaluate");
    assertThat(verdict.downstreamFrame().path("sessionId").asString()).isEqualTo("S1");
    assertThat(verdict.downstreamFrame().path("params").path("value").asInt()).isEqualTo(42);
  }

  @Test
  @DisplayName(
      "⑬ getTargets response filtering: when methodOfPendingCommand matches, targetInfos"
          + " keeps only entries of this context; other methods pass through as-is")
  void getTargetsResponse_filteredByContextId() {
    JsonNode response =
        json(
            "{\"id\":40,\"result\":{\"targetInfos\":["
                + "{\"targetId\":\"T1\",\"type\":\"page\",\"browserContextId\":\""
                + OWN_CONTEXT
                + "\"},"
                + "{\"targetId\":\"TF\",\"type\":\"page\",\"browserContextId\":\""
                + FOREIGN_CONTEXT
                + "\"},"
                + "{\"targetId\":\"T2\",\"type\":\"iframe\",\"browserContextId\":\""
                + OWN_CONTEXT
                + "\"}]}}");

    RewritePipeline.UpstreamVerdict verdict =
        pipeline.handleUpstream(response, "Target.getTargets", state);

    assertThat(verdict.toDownstream()).isTrue();
    assertThat(verdict.ownCommands()).isEmpty();
    JsonNode targetInfos = verdict.downstreamFrame().path("result").path("targetInfos");
    assertThat(targetInfos).hasSize(2);
    assertThat(targetInfos.get(0).path("targetId").asString()).isEqualTo("T1");
    assertThat(targetInfos.get(1).path("targetId").asString()).isEqualTo("T2");

    RewritePipeline.UpstreamVerdict unfiltered =
        pipeline.handleUpstream(response, "Target.createTarget", state);
    assertThat(unfiltered.downstreamFrame()).isSameAs(response);
    assertThat(unfiltered.downstreamFrame().path("result").path("targetInfos")).hasSize(3);
  }

  @Test
  @DisplayName(
      "⑮ foreign attachedToTarget missing sessionId: cannot detach (detach-to-resume"
          + " depends on sessionId), blocked without supplemental detach")
  void foreignAttachedToTargetWithoutSessionId_blockedWithoutDetach() {
    hooks.eventDecision = EventDecision.forward();
    JsonNode event =
        json(
            "{\"method\":\"Target.attachedToTarget\",\"params\":{\"targetInfo\":"
                + "{\"targetId\":\"TF3\",\"browserContextId\":\""
                + FOREIGN_CONTEXT
                + "\"}}}");

    RewritePipeline.UpstreamVerdict verdict = pipeline.handleUpstream(event, null, state);

    assertThat(verdict.toDownstream()).isFalse();
    assertThat(verdict.downstreamFrame()).isNull();
    assertThat(verdict.ownCommands()).isEmpty();
    assertThat(state.targets).isEmpty();
    assertThat(state.sessions).isEmpty();
  }

  @Test
  @DisplayName(
      "⑯ malformed getTargets response (targetInfos not an array): nothing to filter,"
          + " passes through as-is (chrome error semantics reach the client)")
  void getTargetsResponseMalformed_passesThroughUnfiltered() {
    JsonNode nonArrayTargetInfos =
        json("{\"id\":41,\"result\":{\"targetInfos\":\"unexpected-shape\"}}");
    RewritePipeline.UpstreamVerdict verdict =
        pipeline.handleUpstream(nonArrayTargetInfos, "Target.getTargets", state);

    assertThat(verdict.toDownstream()).isTrue();
    assertThat(verdict.downstreamFrame()).isSameAs(nonArrayTargetInfos);
  }

  @Test
  @DisplayName(
      "⑰ PASS_WITH_REWRITE command frame not a JSON object: pipeline fail-fast (defensive;"
          + " normal CDP frames are always objects)")
  void rewriteCommandNonObjectFrame_failsFast() {
    hooks.commandDecision = CommandDecision.passWithRewrite(json("{\"url\":\"about:blank\"}"));
    CdpFrame nonObject = new CdpFrame(json("[1,2]"));

    org.assertj.core.api.Assertions.assertThatThrownBy(
            () -> pipeline.handleCommand(nonObject, state))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("CDP command frame must be a JSON object");
  }

  @Test
  @DisplayName(
      "⑱ FORWARD_WITH_REWRITE event frame not a JSON object: pipeline fail-fast (same"
          + " defense as above)")
  void rewriteEventNonObjectFrame_failsFast() {
    hooks.eventDecision = EventDecision.forwardWithRewrite(json("{\"value\":1}"));
    JsonNode nonObject = json("\"text-frame\"");

    org.assertj.core.api.Assertions.assertThatThrownBy(
            () -> pipeline.handleUpstream(nonObject, null, state))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("CDP event frame must be a JSON object");
  }

  @Test
  @DisplayName(
      "⑲ targetDestroyed frame missing targetId: nothing to revoke, no-op; forwarding"
          + " decided by hooks")
  void targetDestroyedWithoutTargetId_noOpRevoke() {
    state.targets.add("T1");
    hooks.eventDecision = EventDecision.forward();
    JsonNode event = json("{\"method\":\"Target.targetDestroyed\",\"params\":{}}");

    RewritePipeline.UpstreamVerdict verdict = pipeline.handleUpstream(event, null, state);

    assertThat(state.targets).containsExactly("T1");
    assertThat(verdict.toDownstream()).isTrue();
  }

  @Test
  @DisplayName(
      "⑳ detachedFromTarget frame missing sessionId: nothing to revoke, no-op; forwarding"
          + " decided by hooks")
  void detachedFromTargetWithoutSessionId_noOpRevoke() {
    state.sessions.add("S1");
    hooks.eventDecision = EventDecision.forward();
    JsonNode event = json("{\"method\":\"Target.detachedFromTarget\",\"params\":{}}");

    RewritePipeline.UpstreamVerdict verdict = pipeline.handleUpstream(event, null, state);

    assertThat(state.sessions).containsExactly("S1");
    assertThat(verdict.toDownstream()).isTrue();
  }

  @Test
  @DisplayName(
      "⑭ SYNTHESIZE of Browser.close: verdict sets closeDownstreamAfterSend; other"
          + " synthesized commands do not set it")
  void browserCloseSynthesize_setsCloseDownstreamAfterSend() {
    hooks.commandDecision = CommandDecision.synthesize((ObjectNode) json("{}"));
    JsonNode close = json("{\"id\":50,\"method\":\"Browser.close\"}");
    RewritePipeline.DownstreamVerdict closeVerdict =
        pipeline.handleCommand(new CdpFrame(close), state);

    assertThat(closeVerdict.toUpstream()).isFalse();
    assertThat(closeVerdict.clientResponse().path("id").asLong()).isEqualTo(50L);
    assertThat(closeVerdict.clientResponse().path("result")).isEqualTo(json("{}"));
    assertThat(closeVerdict.closeDownstreamAfterSend()).isTrue();

    JsonNode createContext = json("{\"id\":51,\"method\":\"Target.createBrowserContext\"}");
    RewritePipeline.DownstreamVerdict createVerdict =
        pipeline.handleCommand(new CdpFrame(createContext), state);
    assertThat(createVerdict.closeDownstreamAfterSend()).isFalse();
  }

  private static JsonNode json(String literal) {
    return Json.MAPPER.readTree(literal);
  }

  private static final class RecordingHooks implements CdpRelayHooks {

    private final List<String> commandMethods = new ArrayList<>();
    private final List<String> eventMethods = new ArrayList<>();
    private CommandDecision commandDecision = CommandDecision.passThrough();
    private EventDecision eventDecision = EventDecision.forward();

    @Override
    public CommandDecision rewriteCommand(CdpFrame frame, SlotRewriteContext ctx) {
      commandMethods.add(frame.method());
      return commandDecision;
    }

    @Override
    public EventDecision rewriteEvent(CdpFrame frame, SlotRewriteContext ctx) {
      eventMethods.add(frame.method());
      return eventDecision;
    }
  }

  private static final class TestState implements RewritePipeline.ConnState {

    private final Set<String> targets = new HashSet<>();
    private final Set<String> sessions = new HashSet<>();

    @Override
    public String slotId() {
      return "slot-1";
    }

    @Override
    public String contextId() {
      return OWN_CONTEXT;
    }

    @Override
    public Set<String> allowedTargetIds() {
      return targets;
    }

    @Override
    public Set<String> allowedSessionIds() {
      return sessions;
    }

    @Override
    public void allowTarget(String targetId) {
      targets.add(targetId);
    }

    @Override
    public void allowSession(String sessionId) {
      sessions.add(sessionId);
    }

    @Override
    public void revokeTarget(String targetId) {
      targets.remove(targetId);
    }

    @Override
    public void revokeSession(String sessionId) {
      sessions.remove(sessionId);
    }
  }
}
