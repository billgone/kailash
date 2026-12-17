/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.chrome.relay;

import com.wxcount.kailash.sdk.relay.CdpFrame;
import com.wxcount.kailash.sdk.relay.CdpRelayHooks;
import com.wxcount.kailash.sdk.relay.CommandDecision;
import com.wxcount.kailash.sdk.relay.EventDecision;
import com.wxcount.kailash.sdk.relay.SlotRewriteContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * CDP rewrite policy for the chrome category
 * (kailash/docs/superpowers/specs/2026-09-05-kailash-chrome-cdp-design.md §5.2 two-layer model +
 * event filtering, plan Task 9 (kailash/docs/superpowers/plans/2026-09-05-kailash-chrome-cdp.md)) —
 * all rewrite decisions of {@link CdpRelayHooks} are concentrated here; the relay engine executes
 * the decisions with zero chrome knowledge.
 *
 * <p><b>Layer 1: generic parameter sanitization</b> (runs first on every command): recursively
 * scans the params tree (objects + arrays, full depth) for fields whose key is {@code
 * browserContextId} or {@code userContext} (the latter e.g. the {@code partition.userContext}
 * nesting of {@code Storage.*}, same rule):
 *
 * <ul>
 *   <li>value (string) == this slot's contextId → the original value passes, proceed to layer 2;
 *   <li>value != this slot's contextId (including non-string values — those cannot be own) → REJECT
 *       {@code "browserContextId not owned by slot"};
 *   <li>value missing (no occurrence in the whole frame) or NullNode, and the method is in the
 *       INJECT set → PASS_WITH_REWRITE injecting this slot's contextId (with an occurrence, inject
 *       in place at the nested site; with the whole frame missing it, inject the top-level {@code
 *       browserContextId}). INJECT set (exact method-name match): {@code Target.createTarget},
 *       {@code Browser.grantPermissions}, {@code Browser.resetPermissions}, {@code
 *       Browser.setDownloadBehavior}, {@code Browser.setUserAgentOverride}, {@code
 *       Storage.getCookies}, {@code Storage.setCookies}, {@code Storage.clearCookies}; missing/null
 *       on non-INJECT methods is not injected (passed through as-is, chrome semantics handle it).
 * </ul>
 *
 * <p><b>Layer 2: command-level table</b> (after layer 1). Default-deny: every method must be
 * admitted by an explicit special case below, a domain prefix, or a named entry — anything else is
 * REJECTed (2026-12-02 security audit H2; the pre-audit "everything else passes through" default
 * let slot clients drive the whole shared chrome, e.g. {@code Browser.crash} would kill it for all
 * slots):
 *
 * <table>
 *   <tr><th>method (root level)</th><th>decision</th></tr>
 *   <tr><td>{@code Target.setAutoAttach} (no sessionId)</td><td>SYNTHESIZE {@code {}} (the engine
 *       already handles own commands — consistent with the pipeline mechanism's double-layer
 *       coverage)</td></tr>
 *   <tr><td>{@code Target.setAutoAttach} (with sessionId)</td><td>pass through (session-level scope =
 *       this slot's child targets)</td></tr>
 *   <tr><td>{@code Target.createTarget}</td><td>{@code url} scheme gate (see below) passes → PASS;
 *       otherwise REJECT. Applies on both paths: layer 1 (missing/null context, before injection)
 *       and here (explicit own context — an own {@code browserContextId} cannot bypass the
 *       gate)</td></tr>
 *   <tr><td>{@code Target.createBrowserContext}</td><td>SYNTHESIZE {@code {"browserContextId": <own>}}
 *       (idempotent disguise — the client's {@code new_context()} keeps working while only one
 *       physical context exists, spec finding A)</td></tr>
 *   <tr><td>{@code Target.getBrowserContexts}</td><td>SYNTHESIZE {@code {"browserContexts": [<own>]}}</td></tr>
 *   <tr><td>{@code Target.disposeBrowserContext}</td><td>SYNTHESIZE {@code {}} (no-op success — the
 *       client's {@code ctx.close()} teardown must not blow up; the physical context lifecycle
 *       belongs to kailash and is disposed for real only at release)</td></tr>
 *   <tr><td>{@code Target.attachToBrowserTarget}</td><td>REJECT (attaching to the browser itself =
 *       breaking isolation)</td></tr>
 *   <tr><td>{@code Target.sendMessageToTarget}/{@code dispatchMessageFromTarget}</td><td>REJECT
 *       (legacy non-flat routing)</td></tr>
 *   <tr><td>{@code Browser.close}</td><td>SYNTHESIZE {@code {}} (never close the shared chrome; for
 *       SYNTHESIZE plus this method the pipeline sets {@code closeDownstreamAfterSend} and closes
 *       the downstream after sending)</td></tr>
 *   <tr><td>{@code Target.closeTarget}/{@code attachToTarget} (params.targetId)</td>
 *       <td>targetId in the allow set → PASS; not in it or missing (fail-closed) → REJECT</td></tr>
 *   <tr><td>{@code Target.getTargetInfo} (params.targetId)</td><td>targetId in the allow set → PASS;
 *       not in it → REJECT; <b>missing → PASS</b> (no argument = a query about the browser itself —
 *       type=browser, no browserContextId, read-only with no isolation surface; stock playwright
 *       {@code connect_over_cdp} sends this shape during connect (verified on 1.61), rejecting it
 *       would block the client connection entirely)</td></tr>
 *   <tr><td>{@code Target.getTargets}</td><td>pass through (response filtering by contextId belongs
 *       to the pipeline — methodOfPendingCommand routing)</td></tr>
 *   <tr><td>domain prefix in {@link #ALLOWED_COMMAND_PREFIXES}</td><td>pass through — the page
 *       automation domains a slot client legitimately drives ({@code Page.}, {@code Runtime.},
 *       {@code Network.}, {@code DOM.}, {@code CSS.}, {@code Log.}, {@code Performance.}, {@code
 *       Emulation.}, {@code Input.}, {@code Accessibility.}, {@code Storage.}, {@code Database.},
 *       {@code IndexedDB.}, {@code ServiceWorker.}, {@code Fetch.}, {@code Tracing.}, {@code
 *       Profiler.}, {@code HeapProfiler.}, {@code Schema.}, {@code SystemInfo.}); the dot is part of
 *       the prefix ({@code RuntimeX.foo} does not match {@code Runtime.})</td></tr>
 *   <tr><td>in {@link #ALLOWED_BROWSER_COMMANDS}</td><td>pass through — the browser-level
 *       queries/bounds commands stock clients use during connect and window management, plus
 *       {@code Browser.setDownloadBehavior} (stock playwright sends it with an explicit own context
 *       on every {@code new_context()} — e2e gate evidence); every other {@code Browser.*}
 *       (crash/close-process surfaces) is rejected. The remaining three INJECT-set {@code
 *       Browser.*} commands ({@code grantPermissions}/{@code resetPermissions}/{@code
 *       setUserAgentOverride}) keep their layer-1 handling and stay out of this set</td></tr>
 *   <tr><td>in {@link #ALLOWED_EXACT_COMMANDS}</td><td>pass through — {@code Target.setDiscoverTargets}
 *       and {@code WebMCP.enable}: both are sent by the agent-browser connect handshake (evidence:
 *       CDP command probe against agent-browser 0.45.0, 2026-12-02 — the e2e browser suite client);
 *       discovery events stay filtered by the event rules below</td></tr>
 *   <tr><td>everything else</td><td><b>REJECT</b> {@code "CDP method <m> is not allowed on a slot
 *       bridge"} (default-deny, audit H2)</td></tr>
 * </table>
 *
 * <p><b>{@code Target.createTarget} url scheme gate</b> (audit H2; {@link #createTargetUrlGate}):
 * the target-creation command may only open network-reachable or blank pages — {@code url} missing
 * or starting with {@code http://}/{@code https://}/{@code about:} passes; any other scheme ({@code
 * file:}/{@code chrome:}/{@code javascript:}/{@code blob:}/{@code data:}/{@code filesystem:} ...)
 * is REJECTed with {@code "Target.createTarget url scheme is not allowed: <scheme>"} — {@code
 * file:} could read instance-local files into the slot's pages, {@code javascript:} executes script
 * outside the client's normal page surface.
 *
 * <p><b>Event side</b> ({@code rewriteEvent}; payloads are never rewritten before FORWARD — the
 * chrome-native browserContextId is harmless to the own client):
 *
 * <ul>
 *   <li>{@code Target.targetCreated}/{@code targetDestroyed}/{@code targetInfoChanged}: {@code
 *       targetInfo.browserContextId == ctx} → FORWARD (targetCreated does not extend the allow set
 *       — the set is extended only at attachedToTarget, a pipeline mechanism); different or missing
 *       (fail-closed) → DROP;
 *   <li>{@code Target.attachedToTarget}: own → FORWARD (the pipeline mechanism additionally
 *       maintains the allow dual sets); foreign/missing → DROP (the pipeline additionally sends a
 *       detach — this layer's decision matches the mechanism's verdict, a double safety layer);
 *   <li>{@code Target.detachedFromTarget}: params.sessionId in the allowed session set → FORWARD
 *       (revocation belongs to the pipeline mechanism); otherwise → DROP;
 *   <li>all other events (sessionId routing fallback): frame sessionId in the allowed session set →
 *       FORWARD; not in it or no sessionId (fail-closed) → DROP (consistent with the pipeline
 *       whitelist fallback as a double layer).
 * </ul>
 *
 * <p>Stateless: all decision data comes from the read-only {@link SlotRewriteContext} (the allow
 * sets are maintained by the pipeline mechanism), and construction has zero dependencies —
 * registered through ServiceLoader via {@link ChromeCdpRelayHooksProvider}, shared by the engine
 * and the standalone cdp-relay host.
 *
 * @author kailash-app
 * @since 1.0
 */
public final class ChromeCdpRewriter implements CdpRelayHooks {

  /** Layer 1 foreign-value rejection message (locked by the plan). */
  static final String REJECT_NOT_OWNED_CONTEXT = "browserContextId not owned by slot";

  /** Layer 2 target-domain unauthorized rejection message. */
  static final String REJECT_NOT_OWNED_TARGET = "targetId not owned by slot";

  /**
   * Layer 2 default-deny rejection message prefix (audit H2); the rejected method name is appended
   * — {@code "CDP method <m> is not allowed on a slot bridge"}.
   */
  static final String REJECT_METHOD_NOT_ALLOWED = " is not allowed on a slot bridge";

  /** {@code Target.createTarget} url-scheme-gate rejection message prefix (audit H2). */
  static final String REJECT_CREATE_TARGET_URL = "Target.createTarget url scheme is not allowed: ";

  private static final String KEY_BROWSER_CONTEXT_ID = "browserContextId";
  private static final String KEY_USER_CONTEXT = "userContext";
  private static final String FIELD_BROWSER_CONTEXTS = "browserContexts";
  private static final String FIELD_TARGET_INFO = "targetInfo";
  private static final String FIELD_TARGET_ID = "targetId";
  private static final String FIELD_SESSION_ID = "sessionId";
  private static final String FIELD_URL = "url";

  /** Layer 1/2 special-cased method names (exact match). */
  private static final String METHOD_TARGET_CREATE_TARGET = "Target.createTarget";

  private static final ObjectMapper MAPPER = new ObjectMapper();

  /**
   * Layer 1 INJECT set (exact method-name match; the plan locks these eight methods). {@code
   * Browser.*} members are mostly absent from the layer-2 whitelist — when the frame carries its
   * own context (layer 1 declines to rewrite) layer 2's default-deny rejects them; audit H2 accepts
   * that for grantPermissions/resetPermissions/setUserAgentOverride (no e2e-exercised explicit-own
   * flow), while setDownloadBehavior is admitted by name (every stock playwright {@code
   * new_context()} sends it with an explicit own context — see {@link #ALLOWED_BROWSER_COMMANDS}).
   */
  private static final Set<String> INJECT_METHODS =
      Set.of(
          "Target.createTarget",
          "Browser.grantPermissions",
          "Browser.resetPermissions",
          "Browser.setDownloadBehavior",
          "Browser.setUserAgentOverride",
          "Storage.getCookies",
          "Storage.setCookies",
          "Storage.clearCookies");

  /**
   * Layer 2 domain-prefix allowlist (audit H2): the page-automation domains a slot client
   * legitimately drives. Entries include the trailing dot — a {@code RuntimeX.foo} method must not
   * match the {@code Runtime.} prefix.
   */
  static final Set<String> ALLOWED_COMMAND_PREFIXES =
      Set.of(
          "Page.",
          "Runtime.",
          "Network.",
          "DOM.",
          "CSS.",
          "Log.",
          "Performance.",
          "Emulation.",
          "Input.",
          "Accessibility.",
          "Storage.",
          "Database.",
          "IndexedDB.",
          "ServiceWorker.",
          "Fetch.",
          "Tracing.",
          "Profiler.",
          "HeapProfiler.",
          "Schema.",
          "SystemInfo.");

  /**
   * Layer 2 named {@code Browser.*} allowlist (audit H2): browser-level commands stock clients use
   * during connect, context creation and window management. Every other {@code Browser.*} (crash
   * and process-lifecycle surfaces) is rejected. {@code Browser.setDownloadBehavior} is an
   * INJECT-set member that stock playwright sends <b>with an explicit own {@code
   * browserContextId}</b> on every {@code new_context()} (per-context download config) — the
   * explicit-own path lands in layer 2 (layer 1 declines to rewrite), so it must be admitted here
   * (evidence: 2026-12-02 e2e gate, chrome suite test_07 red + playwright-python probe); the
   * remaining three INJECT-set {@code Browser.*} commands (grantPermissions / resetPermissions /
   * setUserAgentOverride) have no e2e-exercised explicit-own flow and stay out (see {@link
   * #INJECT_METHODS}).
   */
  static final Set<String> ALLOWED_BROWSER_COMMANDS =
      Set.of(
          "Browser.getVersion",
          "Browser.getWindowForTarget",
          "Browser.getWindowBounds",
          "Browser.setWindowBounds",
          "Browser.setContentsSizes",
          "Browser.setDownloadBehavior");

  /**
   * Layer 2 exact-name allowlist outside the prefix/ {@code Browser.} sets (audit H2): commands the
   * e2e browser client demonstrably needs, each pinned by the 2026-12-02 agent-browser CDP probe —
   * {@code Target.setDiscoverTargets} (connect handshake tab discovery) and {@code WebMCP.enable}
   * (its WebMCP discovery surface). Discovery events stay subject to the event rules, so neither
   * widens what a slot observes.
   */
  static final Set<String> ALLOWED_EXACT_COMMANDS =
      Set.of("Target.setDiscoverTargets", "WebMCP.enable");

  /** {@code url} schemes admitted by the createTarget gate (prefix form, audit H2). */
  private static final Set<String> CREATE_TARGET_ALLOWED_URL_PREFIXES =
      Set.of("http://", "https://", "about:");

  @Override
  public CommandDecision rewriteCommand(CdpFrame frame, SlotRewriteContext ctx) {
    CommandDecision sanitized = sanitizeContextParams(frame, ctx);
    if (sanitized != null) {
      return sanitized;
    }
    return commandDecision(frame, ctx);
  }

  @Override
  public EventDecision rewriteEvent(CdpFrame frame, SlotRewriteContext ctx) {
    String method = frame.method();
    if (method == null) {
      return EventDecision.drop();
    }
    return switch (method) {

      case "Target.targetCreated",
          "Target.targetDestroyed",
          "Target.targetInfoChanged",
          "Target.attachedToTarget" ->
          ownContextTargetInfo(frame, ctx) ? EventDecision.forward() : EventDecision.drop();
      case "Target.detachedFromTarget" ->
          routedByAllowedSession(
              frame.params().path(FIELD_SESSION_ID).asString(null), ctx);
      default -> routedByAllowedSession(frame.sessionId(), ctx);
    };
  }

  /**
   * Recursively scans the params tree for {@code browserContextId}/{@code userContext} fields and
   * applies the three-way decision.
   *
   * @return {@code null} = sanitization passed and no rewrite is needed (proceed to layer 2);
   *     non-null = a final layer-1 decision (REJECT / PASS_WITH_REWRITE)
   */
  private CommandDecision sanitizeContextParams(CdpFrame frame, SlotRewriteContext ctx) {
    String own = ctx.contextId();
    ScanCounters counters = new ScanCounters();
    scan(frame.params(), own, counters);
    if (counters.foreign) {
      return CommandDecision.reject(REJECT_NOT_OWNED_CONTEXT);
    }

    if (frame.method() == null || !INJECT_METHODS.contains(frame.method())) {
      return null;
    }

    if (METHOD_TARGET_CREATE_TARGET.equals(frame.method())) {
      CommandDecision urlGate = createTargetUrlGate(frame.params());
      if (urlGate != null) {
        return urlGate;
      }
    }
    if (counters.occurrences == 0) {
      ObjectNode rewritten = paramsCopyOrEmpty(frame);
      rewritten.put(KEY_BROWSER_CONTEXT_ID, own);
      return CommandDecision.passWithRewrite(rewritten);
    }
    if (counters.nullSites == 0) {
      return null;
    }
    ObjectNode rewritten = paramsCopyOrEmpty(frame);
    injectNullContexts(rewritten, own);
    return CommandDecision.passWithRewrite(rewritten);
  }

  /**
   * A rewritable deep copy of params; when missing or not an object (a truncated protocol frame),
   * an empty object serves as the injection carrier.
   */
  private static ObjectNode paramsCopyOrEmpty(CdpFrame frame) {
    JsonNode params = frame.params();
    return params instanceof ObjectNode object ? object.deepCopy() : MAPPER.createObjectNode();
  }

  /**
   * Read-only recursive scan: counts context-field occurrences/NullNodes and flags foreign values.
   * Drills into containers (objects/arrays) at full depth — an enumerated list is unreliable, so a
   * generic rule plugs the gaps
   * (kailash/docs/superpowers/specs/2026-09-05-kailash-chrome-cdp-design.md §5.2, layer-1
   * motivation).
   */
  private static void scan(JsonNode node, String own, ScanCounters counters) {
    if (node.isObject()) {
      for (Map.Entry<String, JsonNode> entry : node.properties()) {
        JsonNode value = entry.getValue();
        if (isContextKey(entry.getKey())) {
          counters.occurrences++;
          if (value.isTextual()) {
            if (!own.equals(value.asString())) {
              counters.foreign = true;
            }
          } else if (value.isNull()) {
            counters.nullSites++;
          } else {
            counters.foreign = true;
          }
        }
        if (value.isContainer()) {
          scan(value, own, counters);
        }
      }
    } else if (node.isArray()) {
      for (JsonNode item : node) {
        if (item.isContainer()) {
          scan(item, own, counters);
        }
      }
    }
  }

  /**
   * In-place injection on the deep copy: every NullNode context field is set to this slot's
   * contextId (sites are collected first, then written back in one pass, leaving the iteration view
   * untouched).
   */
  private static void injectNullContexts(ObjectNode params, String own) {
    List<InjectionSite> sites = new ArrayList<>();
    collectNullSites(params, sites);
    for (InjectionSite site : sites) {
      site.holder().put(site.key(), own);
    }
  }

  /**
   * Recursively collects the positions of context fields whose value is a NullNode (holder node +
   * field name).
   */
  private static void collectNullSites(JsonNode node, List<InjectionSite> sites) {
    if (node.isObject()) {
      for (Map.Entry<String, JsonNode> entry : node.properties()) {
        JsonNode value = entry.getValue();
        if (isContextKey(entry.getKey()) && value.isNull()) {
          sites.add(new InjectionSite((ObjectNode) node, entry.getKey()));
        }
        if (value.isContainer()) {
          collectNullSites(value, sites);
        }
      }
    } else if (node.isArray()) {
      for (JsonNode item : node) {
        if (item.isContainer()) {
          collectNullSites(item, sites);
        }
      }
    }
  }

  private static boolean isContextKey(String key) {
    return KEY_BROWSER_CONTEXT_ID.equals(key) || KEY_USER_CONTEXT.equals(key);
  }

  /**
   * Layer 2 decision (commands already admitted by layer 1). Default-deny (audit H2): only the
   * special cases below, the domain prefixes, the named {@code Browser.} commands, and the exact
   * extra commands pass — everything else is REJECTed.
   */
  private CommandDecision commandDecision(CdpFrame frame, SlotRewriteContext ctx) {
    String method = frame.method();
    if (method == null) {
      return CommandDecision.passThrough();
    }
    return switch (method) {
      case "Target.setAutoAttach" ->
          frame.sessionId() == null

              ? CommandDecision.synthesize(MAPPER.createObjectNode())

              : CommandDecision.passThrough();

      case METHOD_TARGET_CREATE_TARGET -> {
        CommandDecision urlGate = createTargetUrlGate(frame.params());
        yield urlGate != null ? urlGate : CommandDecision.passThrough();
      }
      case "Target.createBrowserContext" -> synthesizedContext(ctx);
      case "Target.getBrowserContexts" -> synthesizedContextList(ctx);

      case "Target.disposeBrowserContext", "Browser.close" ->
          CommandDecision.synthesize(MAPPER.createObjectNode());
      case "Target.attachToBrowserTarget" ->
          CommandDecision.reject("attaching to the browser target is not allowed");
      case "Target.sendMessageToTarget", "Target.dispatchMessageFromTarget" ->
          CommandDecision.reject("legacy non-flat message routing is not supported");
      case "Target.closeTarget", "Target.attachToTarget" -> targetGate(frame, ctx);

      case "Target.getTargetInfo" ->
          frame.params().path(FIELD_TARGET_ID).asString(null) == null
              ? CommandDecision.passThrough()
              : targetGate(frame, ctx);

      case "Target.getTargets" -> CommandDecision.passThrough();
      default -> whitelistDecision(method);
    };
  }

  /**
   * Default-deny verdict for a method with no special case (audit H2): admitted by domain prefix /
   * named {@code Browser.} command / exact extra command → PASS; otherwise REJECT with the pinned
   * message carrying the method name.
   */
  private static CommandDecision whitelistDecision(String method) {
    if (allowedByWhitelist(method)) {
      return CommandDecision.passThrough();
    }
    return CommandDecision.reject("CDP method " + method + REJECT_METHOD_NOT_ALLOWED);
  }

  /** Whether {@code method} is admitted by the audit-H2 layer-2 allowlist (see class javadoc). */
  private static boolean allowedByWhitelist(String method) {
    for (String prefix : ALLOWED_COMMAND_PREFIXES) {
      if (method.startsWith(prefix)) {
        return true;
      }
    }
    return ALLOWED_BROWSER_COMMANDS.contains(method) || ALLOWED_EXACT_COMMANDS.contains(method);
  }

  /**
   * {@code Target.createTarget} url scheme gate (audit H2): {@code url} missing, or starting with
   * {@code http://}/{@code https://}/{@code about:} → {@code null} (pass); any other scheme →
   * REJECT with the pinned message carrying the scheme. Applied on both decision paths (layer 1
   * before context injection; layer 2 for explicit own context).
   *
   * @param params the command params (missing/non-object = no url → pass)
   * @return the REJECT decision, or {@code null} when the url is admitted
   */
  static CommandDecision createTargetUrlGate(JsonNode params) {
    String url = params == null ? null : params.path(FIELD_URL).asString(null);
    if (url == null) {
      return null;
    }
    for (String prefix : CREATE_TARGET_ALLOWED_URL_PREFIXES) {
      if (url.startsWith(prefix)) {
        return null;
      }
    }
    return CommandDecision.reject(REJECT_CREATE_TARGET_URL + urlSchemeOf(url));
  }

  /** Scheme fragment for the gate message: text before the first {@code :} (lowercased). */
  private static String urlSchemeOf(String url) {
    int colon = url.indexOf(':');
    String scheme = colon < 0 ? url : url.substring(0, colon);
    return scheme.toLowerCase(Locale.ROOT);
  }

  /**
   * Synthesized {@code {"browserContextId": <own>}} result (createBrowserContext idempotent
   * disguise).
   */
  private static CommandDecision synthesizedContext(SlotRewriteContext ctx) {
    ObjectNode result = MAPPER.createObjectNode();
    result.put(KEY_BROWSER_CONTEXT_ID, ctx.contextId());
    return CommandDecision.synthesize(result);
  }

  /**
   * Synthesized {@code {"browserContexts": [<own>]}} result (getBrowserContexts sees only this
   * slot).
   */
  private static CommandDecision synthesizedContextList(SlotRewriteContext ctx) {
    ObjectNode result = MAPPER.createObjectNode();
    result.set(FIELD_BROWSER_CONTEXTS, MAPPER.createArrayNode().add(ctx.contextId()));
    return CommandDecision.synthesize(result);
  }

  /**
   * Allow-set check for target-domain commands (with targetId): targetId in allowed → PASS; not in
   * it or missing (fail-closed) → REJECT.
   */
  private CommandDecision targetGate(CdpFrame frame, SlotRewriteContext ctx) {
    String targetId = frame.params().path(FIELD_TARGET_ID).asString(null);
    return targetId != null && ctx.allowedTargetIds().contains(targetId)
        ? CommandDecision.passThrough()
        : CommandDecision.reject(REJECT_NOT_OWNED_TARGET);
  }

  /**
   * Whether the event's params.targetInfo.browserContextId matches this slot (missing counts as no
   * match — fail-closed).
   */
  private static boolean ownContextTargetInfo(CdpFrame frame, SlotRewriteContext ctx) {
    String contextId =
        frame.params().path(FIELD_TARGET_INFO).path(KEY_BROWSER_CONTEXT_ID).asString(null);
    return contextId != null && contextId.equals(ctx.contextId());
  }

  /**
   * sessionId routing: in the allowed set → FORWARD; {@code null}/not in it (fail-closed) → DROP.
   */
  private static EventDecision routedByAllowedSession(String sessionId, SlotRewriteContext ctx) {
    return sessionId != null && ctx.allowedSessionIds().contains(sessionId)
        ? EventDecision.forward()
        : EventDecision.drop();
  }

  /** Scan counters (total occurrences / NullNode count / foreign-value flag). */
  private static final class ScanCounters {
    private boolean foreign;
    private int occurrences;
    private int nullSites;
  }

  /** Injection site of a NullNode context field (holder node + field name). */
  private record InjectionSite(ObjectNode holder, String key) {}
}
