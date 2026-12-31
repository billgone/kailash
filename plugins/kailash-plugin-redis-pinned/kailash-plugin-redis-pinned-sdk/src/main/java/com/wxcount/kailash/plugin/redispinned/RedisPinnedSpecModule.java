/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redispinned;

import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.spi.SpecModule;
import java.util.Map;

/**
 * redis-pinned plugin DTO registration (the engine loads this class through ServiceLoader; the
 * {@code META-INF/services/com.wxcount.kailash.sdk.spi.SpecModule} file inside the sdk jar is the
 * only discovery channel).
 *
 * <p>The translation surface is cohesive in this class (pinned and the direct {@code redis}
 * category are both slotted resources — shell parameters are only the base-class fields, no suffix
 * / privilege toggle; content = seed entries, an empty seed yields a null no-op).
 *
 * @author kailash-plugin-redis-pinned
 * @since 0.5.26
 */
public class RedisPinnedSpecModule implements SpecModule {

  @Override
  public Class<? extends SlotSpec> slotSpecType() {
    return RedisPinnedSlotSpec.class;
  }

  @Override
  public Class<? extends ResourceConnection> connectionType() {
    return RedisPinnedConnection.class;
  }

  @Override
  public Map<String, String> urlsOf(ResourceConnection connection, SlotCredentials credentials) {

    return ((RedisPinnedConnection) connection).deriveUrls(credentials);
  }

  @Override
  public Class<? extends SeedSpec> seedSpecType() {
    return RedisPinnedSeedSpec.class;
  }

  @Override
  public Class<? extends SeedPayload> payloadType() {
    return RedisPinnedSeedPayload.class;
  }

  /**
   * Slotted-resource domain size (registration added in the 2026-11-24 merge): 0-15, a
   * protocol-fixed number, same shape as {@code RedisSpecModule} — the engine placement side's
   * single source for picking a position in the agent-only topology is this sdk registration
   * ({@code SlotService} reads {@code SpecModule#resourceSlotCount()}); the default 0 (non-slotted)
   * would make the engine keep the {@code RedisPinnedSlotSpec#resourceName} placeholder name all
   * the way down to the driver, and acquire's {@code lookupDbIndex} would blow up parsing the
   * number (the legacy remote flow needed no registration: position picking lived engine-driver
   * side).
   */
  @Override
  public int resourceSlotCount() {
    return 16;
  }

  /** Slotted resource: no suffix, no privilege toggle — base-class shell fields passed through. */
  @Override
  public ShellSpec toShellSpec(SlotSpec spec) {
    RedisPinnedSlotSpec pinned = (RedisPinnedSlotSpec) spec;
    return new ShellSpec(
        null,
        pinned.precreateResource(),
        pinned.requestedCredentials(),
        pinned.version(),
        null,
        null);
  }

  /**
   * Content translation: a non-empty seed becomes a {@link RedisPinnedSeedPayload}; an empty seed
   * returns {@code null} (the no-op verdict belongs to the engine).
   */
  @Override
  public SeedPayload toSeedPayload(SlotSpec spec) {
    return toSeedPayload(((RedisPinnedSlotSpec) spec).seed());
  }

  /**
   * Standalone provision channel: content always comes from the request-body seed (no structure
   * concept); an empty request yields null.
   */
  @Override
  public SeedPayload toSeedPayload(SlotSpec persistedSpec, SeedSpec requestSeed) {
    return toSeedPayload((RedisPinnedSeedSpec) requestSeed);
  }

  private static SeedPayload toSeedPayload(RedisPinnedSeedSpec seed) {
    if (seed == null || seed.isEmpty()) {
      return null;
    }
    return new RedisPinnedSeedPayload(seed.entries());
  }

  @Override
  public String description() {
    return "A Redis logical database (db index 0-15) reached through the Camellia proxy - the route"
        + " pins the db, channels are isolated per slot (1|<slotId>| prefix), EVAL is restricted to"
        + " registered Lua rules. Use for Redisson-style lock/queue tests that must run behind a"
        + " proxy without cross-slot interference.";
  }

  @Override
  public String usage() {
    return """
        Acquire example: {"spec": {"category": "redis-pinned", "timeoutSeconds": 900, "callerApp": "my-suite", "callerRun": "run-1"}}
        Returns: connection = structured fields (scheme=redis, host/port = the proxy address, db = the pinned db index, view-only), urls = redis (no credentials, deliberately no /db segment - the route pins the db) and redisAuth (credentials in the URL userinfo); resourceName = the pinned db index number, credentials = slot-<slotId> + password (strict two-arg AUTH).
        Usage: connect with the redis/redisAuth url (never SELECT - the route pins the db; the proxy answers SELECT locally; a client-side db setting is inert).
        Notes: EVAL/EVALSHA only runs registered Lua rules (Redisson families are pre-registered); PUBSUB management queries are disabled; no resource entity - any non-null precreateResource value -> 400; credential groups not supported (non-null requestedCredentials -> 400).""";
  }
}
