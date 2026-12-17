/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.chrome.relay;

import com.wxcount.kailash.sdk.relay.CdpFrame;
import com.wxcount.kailash.sdk.relay.CommandDecision;
import com.wxcount.kailash.sdk.relay.EventDecision;
import com.wxcount.kailash.sdk.relay.SlotRewriteContext;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;

class ChromeCdpRewriterTest {

  private static final String OWN = "ctx-own";
  private static final String FOREIGN = "ctx-other";

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private final ChromeCdpRewriter rewriter = new ChromeCdpRewriter();
  private final TestCtx ctx = new TestCtx();

  @Test
  @DisplayName("layer1 own value: browserContextId == slot contextId → PASS_THROUGH unchanged")
  void layer1_ownBrowserContextId_passesAsIs() {
    CommandDecision decision =
        command(
            "{\"id\":1,\"method\":\"Target.createTarget\","
                + "\"params\":{\"url\":\"about:blank\",\"browserContextId\":\""
                + OWN
                + "\"}}");

    assertThat(decision.action()).isEqualTo(CommandDecision.Action.PASS_THROUGH);
    assertThat(decision.rewrittenParams()).isNull();
  }

  @Test
  @DisplayName("layer1 foreign: browserContextId != slot contextId → REJECT (pinned message)")
  void layer1_foreignBrowserContextId_rejected() {
    CommandDecision decision =
        command(
            "{\"id\":2,\"method\":\"Target.createTarget\","
                + "\"params\":{\"url\":\"about:blank\",\"browserContextId\":\""
                + FOREIGN
                + "\"}}");

    assertThat(decision.action()).isEqualTo(CommandDecision.Action.REJECT);
    assertThat(decision.errorMessage()).isEqualTo("browserContextId not owned by slot");
  }

  @Test
  @DisplayName(
      "layer1 missing injection: INJECT method (createTarget) lacks browserContextId"
          + " → inject the slot contextId and forward rewritten")
  void layer1_missingContext_injectedOnInjectMethod() {
    CommandDecision decision =
        command(
            "{\"id\":3,\"method\":\"Target.createTarget\",\"params\":{\"url\":\"about:blank\"}}");

    assertThat(decision.action()).isEqualTo(CommandDecision.Action.PASS_WITH_REWRITE);
    assertThat(decision.rewrittenParams())
        .isEqualTo(
            MAPPER.readTree("{\"url\":\"about:blank\",\"browserContextId\":\"" + OWN + "\"}"));
  }

  @Test
  @DisplayName("layer1 null injection: INJECT method browserContextId:null → injected")
  void layer1_nullContext_injectedOnInjectMethod() {
    CommandDecision decision =
        command(
            "{\"id\":4,\"method\":\"Storage.getCookies\",\"params\":{\"browserContextId\":null}}");

    assertThat(decision.action()).isEqualTo(CommandDecision.Action.PASS_WITH_REWRITE);
    assertThat(decision.rewrittenParams())
        .isEqualTo(MAPPER.readTree("{\"browserContextId\":\"" + OWN + "\"}"));
  }

  @Test
  @DisplayName(
      "layer1 non-INJECT method missing: not injected (Network.getCookies is not in the"
          + " INJECT set → passes as-is, chrome semantics handle it)")
  void layer1_missingContext_notInjectedOnOtherMethod() {
    CommandDecision decision =
        command("{\"id\":5,\"method\":\"Network.getCookies\",\"params\":{}}");

    assertThat(decision.action()).isEqualTo(CommandDecision.Action.PASS_THROUGH);
  }

  @Test
  @DisplayName("layer1 nested partition.userContext (own): same rule passes, no rewrite")
  void layer1_ownUserContextInNestedPartition_passes() {
    CommandDecision decision =
        command(
            "{\"id\":6,\"method\":\"Storage.getCookies\","
                + "\"params\":{\"partition\":{\"userContext\":\""
                + OWN
                + "\"}}}");

    assertThat(decision.action()).isEqualTo(CommandDecision.Action.PASS_THROUGH);
  }

  @Test
  @DisplayName(
      "layer1 nested partition.userContext (foreign): recursive scan hit → REJECT"
          + " (deep fields are not missed)")
  void layer1_foreignUserContextInNestedPartition_rejected() {
    CommandDecision decision =
        command(
            "{\"id\":7,\"method\":\"Storage.setCookies\","
                + "\"params\":{\"cookies\":[{\"name\":\"a\",\"value\":\"b\"}],"
                + "\"partition\":{\"userContext\":\""
                + FOREIGN
                + "\"}}}");

    assertThat(decision.action()).isEqualTo(CommandDecision.Action.REJECT);
    assertThat(decision.errorMessage()).isEqualTo("browserContextId not owned by slot");
  }

  @Test
  @DisplayName(
      "layer1 nested partition.userContext null: inject in place (rewrite partition.userContext,"
          + " no top-level browserContextId added)")
  void layer1_nullUserContextInNestedPartition_injectedInPlace() {
    CommandDecision decision =
        command(
            "{\"id\":8,\"method\":\"Storage.setCookies\","
                + "\"params\":{\"partition\":{\"userContext\":null}}}");

    assertThat(decision.action()).isEqualTo(CommandDecision.Action.PASS_WITH_REWRITE);
    assertThat(decision.rewrittenParams())
        .isEqualTo(MAPPER.readTree("{\"partition\":{\"userContext\":\"" + OWN + "\"}}"));
  }

  @Test
  @DisplayName(
      "layer1 INJECT method with no context field in the frame: inject top-level browserContextId"
          + " (partition object present but no userContext key = no occurrence)")
  void layer1_noOccurrenceOnInjectMethod_injectsTopLevel() {
    CommandDecision decision =
        command(
            "{\"id\":9,\"method\":\"Storage.getCookies\","
                + "\"params\":{\"partition\":{\"topLevel\":true}}}");

    assertThat(decision.action()).isEqualTo(CommandDecision.Action.PASS_WITH_REWRITE);
    assertThat(decision.rewrittenParams())
        .isEqualTo(
            MAPPER.readTree(
                "{\"partition\":{\"topLevel\":true},\"browserContextId\":\"" + OWN + "\"}"));
  }

  @Test
  @DisplayName(
      "layer1 own value on non-INJECT method: an own value on any method passes"
          + " (general rule, beyond the enum lists)")
  void layer1_ownValueOnNonInjectMethod_passes() {
    CommandDecision decision =
        command(
            "{\"id\":10,\"method\":\"Network.deleteCookies\","
                + "\"params\":{\"name\":\"x\",\"browserContextId\":\""
                + OWN
                + "\"}}");

    assertThat(decision.action()).isEqualTo(CommandDecision.Action.PASS_THROUGH);
  }

  @Test
  @DisplayName("layer1 non-string value: browserContextId:42 cannot be own → REJECT as foreign")
  void layer1_nonStringContextValue_rejected() {
    CommandDecision decision =
        command(
            "{\"id\":11,\"method\":\"Target.createTarget\","
                + "\"params\":{\"browserContextId\":42}}");

    assertThat(decision.action()).isEqualTo(CommandDecision.Action.REJECT);
  }

  @Test
  @DisplayName(
      "layer1 deep array recursion: foreign browserContextId inside an array element"
          + " → REJECT (scan covers full container depth)")
  void layer1_contextFieldInsideArray_scanned() {
    CommandDecision decision =
        command(
            "{\"id\":12,\"method\":\"Storage.setCookies\","
                + "\"params\":{\"cookies\":[{\"name\":\"a\",\"browserContextId\":\""
                + FOREIGN
                + "\"}]}}");

    assertThat(decision.action()).isEqualTo(CommandDecision.Action.REJECT);
  }

  @Test
  @DisplayName("layer2 setAutoAttach (root, no sessionId): SYNTHESIZE empty result")
  void setAutoAttachRoot_synthesizesEmpty() {
    CommandDecision decision =
        command(
            "{\"id\":20,\"method\":\"Target.setAutoAttach\","
                + "\"params\":{\"autoAttach\":true,\"flatten\":true}}");

    assertThat(decision.action()).isEqualTo(CommandDecision.Action.SYNTHESIZE);
    assertThat(decision.synthesizedResult()).isEqualTo(MAPPER.readTree("{}"));
  }

  @Test
  @DisplayName(
      "layer2 setAutoAttach with sessionId: passes through (session scope = this slot's"
          + " child targets, no privilege surface)")
  void setAutoAttachWithSessionId_passesThrough() {
    CommandDecision decision =
        command(
            "{\"id\":21,\"method\":\"Target.setAutoAttach\",\"sessionId\":\"S1\","
                + "\"params\":{\"autoAttach\":true}}");

    assertThat(decision.action()).isEqualTo(CommandDecision.Action.PASS_THROUGH);
  }

  @Test
  @DisplayName("layer2 createBrowserContext: SYNTHESIZE slot contextId (idempotent disguise)")
  void createBrowserContext_synthesizesOwnContextId() {
    CommandDecision decision = command("{\"id\":22,\"method\":\"Target.createBrowserContext\"}");

    assertThat(decision.action()).isEqualTo(CommandDecision.Action.SYNTHESIZE);
    assertThat(decision.synthesizedResult())
        .isEqualTo(MAPPER.readTree("{\"browserContextId\":\"" + OWN + "\"}"));
  }

  @Test
  @DisplayName("layer2 getBrowserContexts: SYNTHESIZE a list containing only the slot contextId")
  void getBrowserContexts_synthesizesOwnOnly() {
    CommandDecision decision = command("{\"id\":23,\"method\":\"Target.getBrowserContexts\"}");

    assertThat(decision.action()).isEqualTo(CommandDecision.Action.SYNTHESIZE);
    assertThat(decision.synthesizedResult())
        .isEqualTo(MAPPER.readTree("{\"browserContexts\":[\"" + OWN + "\"]}"));
  }

  @Test
  @DisplayName(
      "layer2 disposeBrowserContext: SYNTHESIZE empty no-op success (ctx.close()"
          + " teardown is safe; not forwarded)")
  void disposeBrowserContext_synthesizesNoopSuccess() {
    CommandDecision decision = command("{\"id\":24,\"method\":\"Target.disposeBrowserContext\"}");

    assertThat(decision.action()).isEqualTo(CommandDecision.Action.SYNTHESIZE);
    assertThat(decision.synthesizedResult()).isEqualTo(MAPPER.readTree("{}"));
  }

  @Test
  @DisplayName(
      "layer2 disposeBrowserContext with own value: after layer1 passes, layer2 still"
          + " no-op intercepts (not forwarded to chrome)")
  void disposeBrowserContext_ownParam_synthesizesNotForwarded() {
    CommandDecision decision =
        command(
            "{\"id\":25,\"method\":\"Target.disposeBrowserContext\","
                + "\"params\":{\"browserContextId\":\""
                + OWN
                + "\"}}");

    assertThat(decision.action()).isEqualTo(CommandDecision.Action.SYNTHESIZE);
    assertThat(decision.synthesizedResult()).isEqualTo(MAPPER.readTree("{}"));
  }

  @Test
  @DisplayName(
      "layer2 disposeBrowserContext with foreign value: layer1 rejects first (layer-order"
          + " proof — rejected at layer1, not slipped through by the layer2 no-op)")
  void disposeBrowserContext_foreignParam_layer1RejectsFirst() {
    CommandDecision decision =
        command(
            "{\"id\":26,\"method\":\"Target.disposeBrowserContext\","
                + "\"params\":{\"browserContextId\":\""
                + FOREIGN
                + "\"}}");

    assertThat(decision.action()).isEqualTo(CommandDecision.Action.REJECT);
    assertThat(decision.errorMessage()).isEqualTo("browserContextId not owned by slot");
  }

  @Test
  @DisplayName("layer2 attachToBrowserTarget: REJECT (attach to the browser = breaks isolation)")
  void attachToBrowserTarget_rejected() {
    CommandDecision decision = command("{\"id\":27,\"method\":\"Target.attachToBrowserTarget\"}");

    assertThat(decision.action()).isEqualTo(CommandDecision.Action.REJECT);
  }

  @Test
  @DisplayName(
      "layer2 legacy non-flat pair: sendMessageToTarget / dispatchMessageFromTarget"
          + " both REJECT")
  void legacyMessageRouting_rejected() {
    CommandDecision send =
        command(
            "{\"id\":28,\"method\":\"Target.sendMessageToTarget\",\"params\":{\"message\":\"x\"}}");
    CommandDecision dispatch =
        command(
            "{\"id\":29,\"method\":\"Target.dispatchMessageFromTarget\",\"params\":{\"message\":\"x\"}}");

    assertThat(send.action()).isEqualTo(CommandDecision.Action.REJECT);
    assertThat(dispatch.action()).isEqualTo(CommandDecision.Action.REJECT);
  }

  @Test
  @DisplayName(
      "layer2 Browser.close: SYNTHESIZE empty result (never closes the shared chrome;"
          + " the post-dispatch shutdown path goes through the pipeline verdict)")
  void browserClose_synthesizesEmpty() {
    CommandDecision decision = command("{\"id\":30,\"method\":\"Browser.close\"}");

    assertThat(decision.action()).isEqualTo(CommandDecision.Action.SYNTHESIZE);
    assertThat(decision.synthesizedResult()).isEqualTo(MAPPER.readTree("{}"));
  }

  @Test
  @DisplayName(
      "layer2 target command allowlist: closeTarget/attachToTarget/getTargetInfo with targetId"
          + " ∈ allowed → PASS")
  void targetGate_allowedTargetIds_pass() {
    ctx.targets.add("T1");
    for (String method :
        new String[] {"Target.closeTarget", "Target.attachToTarget", "Target.getTargetInfo"}) {
      CommandDecision decision =
          command("{\"id\":31,\"method\":\"" + method + "\",\"params\":{\"targetId\":\"T1\"}}");
      assertThat(decision.action()).as(method).isEqualTo(CommandDecision.Action.PASS_THROUGH);
    }
  }

  @Test
  @DisplayName("layer2 target triple overreach: targetId ∉ allowed → REJECT")
  void targetGate_targetOutsideAllowlist_rejected() {
    ctx.targets.add("T1");
    CommandDecision decision =
        command("{\"id\":32,\"method\":\"Target.closeTarget\",\"params\":{\"targetId\":\"T-x\"}}");

    assertThat(decision.action()).isEqualTo(CommandDecision.Action.REJECT);
    assertThat(decision.errorMessage()).isEqualTo("targetId not owned by slot");
  }

  @Test
  @DisplayName(
      "layer2 getTargetInfo missing targetId: PASS (no-arg = browser self query, read-only, no"
          + " isolation surface; stock playwright connect_over_cdp sends this at connect time —"
          + " rejecting it would block the client connection, pinned by e2e Task 13)")
  void getTargetInfo_missingTargetId_passesAsBrowserSelfQuery() {
    CommandDecision decision = command("{\"id\":33,\"method\":\"Target.getTargetInfo\"}");

    assertThat(decision.action()).isEqualTo(CommandDecision.Action.PASS_THROUGH);
  }

  @Test
  @DisplayName(
      "layer2 closeTarget/attachToTarget missing targetId: fail-closed REJECT"
          + " (operational commands have no default target, no guessing)")
  void targetGate_missingTargetId_rejected() {
    for (String method : new String[] {"Target.closeTarget", "Target.attachToTarget"}) {
      CommandDecision decision = command("{\"id\":36,\"method\":\"" + method + "\"}");
      assertThat(decision.action()).as(method).isEqualTo(CommandDecision.Action.REJECT);
    }
  }

  @Test
  @DisplayName("layer2 getTargets: passes through (response filtering belongs to the pipeline)")
  void getTargets_passesThrough() {
    CommandDecision decision = command("{\"id\":34,\"method\":\"Target.getTargets\"}");

    assertThat(decision.action()).isEqualTo(CommandDecision.Action.PASS_THROUGH);
  }

  @Test
  @DisplayName(
      "layer2 prefix whitelist: Page.navigate ∈ Page. prefix → passes (2026-12-02 audit H2"
          + " default-deny rewrite)")
  void prefixWhitelistCommand_passesThrough() {
    CommandDecision decision =
        command("{\"id\":35,\"method\":\"Page.navigate\",\"params\":{\"url\":\"http://x\"}}");

    assertThat(decision.action()).isEqualTo(CommandDecision.Action.PASS_THROUGH);
  }

  @Test
  @DisplayName(
      "layer2 whitelist default-deny: Browser.crash ∉ prefix/named sets → REJECT (pinned message)")
  void whitelist_deniedCommand_rejected() {
    CommandDecision decision = command("{\"id\":40,\"method\":\"Browser.crash\"}");

    assertThat(decision.action()).isEqualTo(CommandDecision.Action.REJECT);
    assertThat(decision.errorMessage())
        .isEqualTo("CDP method Browser.crash is not allowed on a slot bridge");
  }

  @Test
  @DisplayName(
      "layer2 whitelist default-deny: Target.exposeDevToolsProtocol (privilege-escalation"
          + " surface) → REJECT")
  void whitelist_deniedTargetCommand_rejected() {
    CommandDecision decision =
        command(
            "{\"id\":41,\"method\":\"Target.exposeDevToolsProtocol\","
                + "\"params\":{\"targetId\":\"T1\"}}");

    assertThat(decision.action()).isEqualTo(CommandDecision.Action.REJECT);
    assertThat(decision.errorMessage())
        .isEqualTo("CDP method Target.exposeDevToolsProtocol is not allowed on a slot bridge");
  }

  @Test
  @DisplayName(
      "layer2 prefix must include the dot: RuntimeX.foo does not match Runtime. → REJECT"
          + " (prefix-spoofing guard)")
  void whitelist_prefixIsDotExact_rejectsSpoofedPrefix() {
    CommandDecision decision = command("{\"id\":42,\"method\":\"RuntimeX.foo\"}");

    assertThat(decision.action()).isEqualTo(CommandDecision.Action.REJECT);
  }

  @Test
  @DisplayName(
      "layer2 whitelist: Runtime.evaluate (prefix) and the named Browser commands" + " → PASS")
  void whitelist_allowedCommands_pass() {
    assertThat(
            command("{\"id\":43,\"method\":\"Runtime.evaluate\",\"params\":{\"expression\":\"1\"}}")
                .action())
        .isEqualTo(CommandDecision.Action.PASS_THROUGH);
    for (String method :
        new String[] {
          "Browser.getVersion",
          "Browser.getWindowForTarget",
          "Browser.getWindowBounds",
          "Browser.setWindowBounds",
          "Browser.setContentsSizes"
        }) {
      CommandDecision decision = command("{\"id\":44,\"method\":\"" + method + "\"}");
      assertThat(decision.action()).as(method).isEqualTo(CommandDecision.Action.PASS_THROUGH);
    }

    org.assertj.core.api.Assertions.assertThat(ChromeCdpRewriter.ALLOWED_BROWSER_COMMANDS)
        .containsExactlyInAnyOrder(
            "Browser.getVersion",
            "Browser.getWindowForTarget",
            "Browser.getWindowBounds",
            "Browser.setWindowBounds",
            "Browser.setContentsSizes",
            "Browser.setDownloadBehavior");
  }

  @Test
  @DisplayName(
      "layer2 whitelist: Browser.setDownloadBehavior without context → layer1 injects own"
          + " contextId (PASS_WITH_REWRITE, INJECT semantics) — never hits the whitelist deny")
  void whitelist_browserSetDownloadBehavior_contextless_injected() {
    CommandDecision decision =
        command(
            "{\"id\":53,\"method\":\"Browser.setDownloadBehavior\","
                + "\"params\":{\"behavior\":\"allow\"}}");

    assertThat(decision.action()).isEqualTo(CommandDecision.Action.PASS_WITH_REWRITE);
    assertThat(decision.rewrittenParams())
        .isEqualTo(
            MAPPER.readTree("{\"behavior\":\"allow\",\"browserContextId\":\"" + OWN + "\"}"));
  }

  @Test
  @DisplayName(
      "layer2 whitelist: Browser.setDownloadBehavior with explicit own contextId → PASS"
          + " (stock playwright sends it on every new_context() with its own contextId —"
          + " e2e gate evidence: chrome suite test_07 red, probe 2026-12-02)")
  void whitelist_browserSetDownloadBehavior_explicitOwnContext_passes() {
    CommandDecision decision =
        command(
            "{\"id\":52,\"method\":\"Browser.setDownloadBehavior\","
                + "\"params\":{\"behavior\":\"allow\",\"browserContextId\":\""
                + OWN
                + "\"}}");

    assertThat(decision.action()).isEqualTo(CommandDecision.Action.PASS_THROUGH);
  }

  @Test
  @DisplayName(
      "layer2 whitelist: Target.setDiscoverTargets + WebMCP.enable → PASS (agent-browser"
          + " connect handshake sends both — probe evidence 2026-12-02, e2e browser suite client)")
  void whitelist_agentBrowserConnectCommands_pass() {
    for (String method : new String[] {"Target.setDiscoverTargets", "WebMCP.enable"}) {
      CommandDecision decision = command("{\"id\":45,\"method\":\"" + method + "\"}");
      assertThat(decision.action()).as(method).isEqualTo(CommandDecision.Action.PASS_THROUGH);
    }
  }

  @Test
  @DisplayName(
      "layer2 createTarget url gate (layer1, missing context): url=file:///etc/passwd → REJECT"
          + " before injection (pinned scheme message)")
  void createTarget_fileUrl_rejectedBeforeInjection() {
    CommandDecision decision =
        command(
            "{\"id\":46,\"method\":\"Target.createTarget\",\"params\":{\"url\":\"file:///etc/passwd\"}}");

    assertThat(decision.action()).isEqualTo(CommandDecision.Action.REJECT);
    assertThat(decision.rewrittenParams()).isNull();
    assertThat(decision.errorMessage())
        .isEqualTo("Target.createTarget url scheme is not allowed: file");
  }

  @Test
  @DisplayName(
      "layer2 createTarget url gate: url=https://x → PASS_WITH_REWRITE with injected"
          + " contextId (INJECT semantics preserved)")
  void createTarget_httpsUrl_injectsAndPasses() {
    CommandDecision decision =
        command(
            "{\"id\":47,\"method\":\"Target.createTarget\",\"params\":{\"url\":\"https://x\"}}");

    assertThat(decision.action()).isEqualTo(CommandDecision.Action.PASS_WITH_REWRITE);
    assertThat(decision.rewrittenParams())
        .isEqualTo(MAPPER.readTree("{\"url\":\"https://x\",\"browserContextId\":\"" + OWN + "\"}"));
  }

  @Test
  @DisplayName(
      "layer2 createTarget url gate: url=javascript:... → REJECT (script-url navigation"
          + " surface)")
  void createTarget_javascriptUrl_rejected() {
    CommandDecision decision =
        command(
            "{\"id\":48,\"method\":\"Target.createTarget\",\"params\":{\"url\":\"javascript:alert(1)\"}}");

    assertThat(decision.action()).isEqualTo(CommandDecision.Action.REJECT);
    assertThat(decision.errorMessage())
        .isEqualTo("Target.createTarget url scheme is not allowed: javascript");
  }

  @Test
  @DisplayName(
      "layer2 createTarget url gate: missing url → PASS_WITH_REWRITE (about:blank shell"
          + " shape; chrome semantics handle the argument)")
  void createTarget_missingUrl_injectsAndPasses() {
    CommandDecision decision = command("{\"id\":49,\"method\":\"Target.createTarget\"}");

    assertThat(decision.action()).isEqualTo(CommandDecision.Action.PASS_WITH_REWRITE);
    assertThat(decision.rewrittenParams())
        .isEqualTo(MAPPER.readTree("{\"browserContextId\":\"" + OWN + "\"}"));
  }

  @Test
  @DisplayName(
      "layer2 createTarget url gate (layer2, explicit own context): file url with own"
          + " browserContextId → still REJECT (own value cannot bypass the scheme gate)")
  void createTarget_explicitOwnContext_fileUrl_rejected() {
    CommandDecision decision =
        command(
            "{\"id\":50,\"method\":\"Target.createTarget\",\"params\":{\"url\":\"file:///etc/passwd\","
                + "\"browserContextId\":\""
                + OWN
                + "\"}}");

    assertThat(decision.action()).isEqualTo(CommandDecision.Action.REJECT);
    assertThat(decision.errorMessage())
        .isEqualTo("Target.createTarget url scheme is not allowed: file");
  }

  @Test
  @DisplayName(
      "layer1 INJECT set untouched: Browser.grantPermissions without context → injects own"
          + " contextId and passes (layer1 terminal — never hits the layer2 whitelist)")
  void layer1_injectMethods_stillInjected() {
    CommandDecision decision =
        command(
            "{\"id\":51,\"method\":\"Browser.grantPermissions\","
                + "\"params\":{\"permissions\":[\"geolocation\"]}}");

    assertThat(decision.action()).isEqualTo(CommandDecision.Action.PASS_WITH_REWRITE);
    assertThat(decision.rewrittenParams())
        .isEqualTo(
            MAPPER.readTree(
                "{\"permissions\":[\"geolocation\"],\"browserContextId\":\"" + OWN + "\"}"));
  }

  @Test
  @DisplayName(
      "events target triple lifecycle (own): targetInfo.browserContextId == ctx → FORWARD"
          + " (no pre-seeded allowlist needed — added only at attachedToTarget)")
  void targetLifecycle_ownContext_forwards() {
    assertThat(ctx.targets).isEmpty();
    for (String method :
        new String[] {
          "Target.targetCreated", "Target.targetDestroyed", "Target.targetInfoChanged"
        }) {
      EventDecision decision =
          event(
              "{\"method\":\""
                  + method
                  + "\",\"params\":{\"targetInfo\":{\"targetId\":\"T1\",\"browserContextId\":\""
                  + OWN
                  + "\"}}}");
      assertThat(decision.action()).as(method).isEqualTo(EventDecision.Action.FORWARD);
    }
  }

  @Test
  @DisplayName(
      "events target lifecycle (foreign): targetCreated/targetInfoChanged with browserContextId"
          + " != ctx → DROP")
  void targetLifecycle_foreignContext_drops() {
    EventDecision created =
        event(
            "{\"method\":\"Target.targetCreated\",\"params\":{\"targetInfo\":"
                + "{\"targetId\":\"T-f\",\"browserContextId\":\""
                + FOREIGN
                + "\"}}}");
    EventDecision changed =
        event(
            "{\"method\":\"Target.targetInfoChanged\",\"params\":{\"targetInfo\":"
                + "{\"targetId\":\"T-f\",\"browserContextId\":\""
                + FOREIGN
                + "\"}}}");

    assertThat(created.action()).isEqualTo(EventDecision.Action.DROP);
    assertThat(changed.action()).isEqualTo(EventDecision.Action.DROP);
  }

  @Test
  @DisplayName("events target lifecycle missing browserContextId → fail-closed DROP (not own)")
  void targetLifecycle_missingContext_failClosedDrops() {
    EventDecision decision =
        event(
            "{\"method\":\"Target.targetCreated\","
                + "\"params\":{\"targetInfo\":{\"targetId\":\"T-m\"}}}");

    assertThat(decision.action()).isEqualTo(EventDecision.Action.DROP);
  }

  @Test
  @DisplayName("events without method: no known semantics → fail-closed DROP")
  void event_nullMethod_dropped() {
    EventDecision decision = event("{\"params\":{\"targetInfo\":{\"targetId\":\"T1\"}}}");

    assertThat(decision.action()).isEqualTo(EventDecision.Action.DROP);
  }

  @Test
  @DisplayName("events attachedToTarget: own → FORWARD; foreign/missing browserContextId → DROP")
  void attachedToTarget_ownForwardsForeignDrops() {
    EventDecision own =
        event(
            "{\"method\":\"Target.attachedToTarget\",\"params\":{\"sessionId\":\"S1\","
                + "\"targetInfo\":{\"targetId\":\"T1\",\"browserContextId\":\""
                + OWN
                + "\"}}}");
    EventDecision foreign =
        event(
            "{\"method\":\"Target.attachedToTarget\",\"params\":{\"sessionId\":\"S-f\","
                + "\"targetInfo\":{\"targetId\":\"T-f\",\"browserContextId\":\""
                + FOREIGN
                + "\"}}}");
    EventDecision missing =
        event(
            "{\"method\":\"Target.attachedToTarget\","
                + "\"params\":{\"sessionId\":\"S-m\",\"targetInfo\":{\"targetId\":\"T-m\"}}}");

    assertThat(own.action()).isEqualTo(EventDecision.Action.FORWARD);
    assertThat(foreign.action()).isEqualTo(EventDecision.Action.DROP);
    assertThat(missing.action()).isEqualTo(EventDecision.Action.DROP);
  }

  @Test
  @DisplayName("events detachedFromTarget: params.sessionId ∈ allowed → FORWARD")
  void detachedFromTarget_ownSession_forwards() {
    ctx.sessions.add("S1");
    EventDecision decision =
        event("{\"method\":\"Target.detachedFromTarget\",\"params\":{\"sessionId\":\"S1\"}}");

    assertThat(decision.action()).isEqualTo(EventDecision.Action.FORWARD);
  }

  @Test
  @DisplayName("events detachedFromTarget: params.sessionId ∉ allowed → DROP")
  void detachedFromTarget_foreignSession_drops() {
    ctx.sessions.add("S1");
    EventDecision decision =
        event("{\"method\":\"Target.detachedFromTarget\",\"params\":{\"sessionId\":\"S-x\"}}");

    assertThat(decision.action()).isEqualTo(EventDecision.Action.DROP);
  }

  @Test
  @DisplayName("events others (sessionId routing): frame sessionId ∈ allowed → FORWARD; ∉ → DROP")
  void pageEvent_sessionAllowlist_routes() {
    ctx.sessions.add("S1");
    EventDecision inside =
        event("{\"method\":\"Runtime.consoleAPICalled\",\"sessionId\":\"S1\",\"params\":{}}");
    EventDecision outside =
        event("{\"method\":\"Runtime.consoleAPICalled\",\"sessionId\":\"S-x\",\"params\":{}}");

    assertThat(inside.action()).isEqualTo(EventDecision.Action.FORWARD);
    assertThat(outside.action()).isEqualTo(EventDecision.Action.DROP);
  }

  @Test
  @DisplayName("events without sessionId (non-Target lifecycle): fail-closed DROP")
  void pageEvent_withoutSessionId_failClosedDrops() {
    EventDecision decision = event("{\"method\":\"Target.targetCrashed\",\"params\":{}}");

    assertThat(decision.action()).isEqualTo(EventDecision.Action.DROP);
  }

  @Test
  @DisplayName("layer1: malformed command frame without method does not NPE, passes through")
  void commandFrame_withoutMethod_noNpePassesThrough() {
    CommandDecision decision = command("{\"id\":1}");
    assertThat(decision.action()).isEqualTo(CommandDecision.Action.PASS_THROUGH);
  }

  private CommandDecision command(String json) {
    return rewriter.rewriteCommand(new CdpFrame(MAPPER.readTree(json)), ctx);
  }

  private EventDecision event(String json) {
    return rewriter.rewriteEvent(new CdpFrame(MAPPER.readTree(json)), ctx);
  }

  private static final class TestCtx implements SlotRewriteContext {

    private final Set<String> targets = new HashSet<>();
    private final Set<String> sessions = new HashSet<>();

    @Override
    public String slotId() {
      return "slot-1";
    }

    @Override
    public String contextId() {
      return OWN;
    }

    @Override
    public Set<String> allowedTargetIds() {
      return targets;
    }

    @Override
    public Set<String> allowedSessionIds() {
      return sessions;
    }
  }
}
