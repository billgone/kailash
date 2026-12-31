/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redisns;

import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.spi.SpecModule;
import java.util.Map;

/**
 * redis-ns plugin DTO registration. ns is a non-slotted resource (no suffix / privilege toggle) —
 * the shell parameters are only the base-class fields, and translation logic is cohesive in this
 * class (no separate translator: unlike the direct {@code redis} category, ns has no plugin-owned
 * shell parameter that would need a translation layer).
 *
 * @author kailash-plugin-redis-ns
 * @since 0.5.26
 */
public class RedisNsSpecModule implements SpecModule {
  @Override
  public Class<? extends SlotSpec> slotSpecType() {
    return RedisNsSlotSpec.class;
  }

  @Override
  public Class<? extends ResourceConnection> connectionType() {
    return RedisNsConnection.class;
  }

  @Override
  public Map<String, String> urlsOf(ResourceConnection connection, SlotCredentials credentials) {

    return ((RedisNsConnection) connection).deriveUrls(credentials);
  }

  @Override
  public Class<? extends SeedSpec> seedSpecType() {
    return RedisNsSeedSpec.class;
  }

  @Override
  public Class<? extends SeedPayload> payloadType() {
    return RedisNsSeedPayload.class;
  }

  @Override
  public ShellSpec toShellSpec(SlotSpec spec) {

    return new ShellSpec(
        null, spec.precreateResource(), spec.requestedCredentials(), spec.version(), null, null);
  }

  @Override
  public SeedPayload toSeedPayload(SlotSpec spec) {
    return toSeedPayload(((RedisNsSlotSpec) spec).seed());
  }

  @Override
  public SeedPayload toSeedPayload(SlotSpec persistedSpec, SeedSpec requestSeed) {

    return toSeedPayload((RedisNsSeedSpec) requestSeed);
  }

  /**
   * Direct content translation: a non-empty seed becomes a {@link RedisNsSeedPayload}; a null/empty
   * seed returns {@code null} (no-op).
   */
  private SeedPayload toSeedPayload(RedisNsSeedSpec seed) {
    if (seed == null || seed.isEmpty()) {
      return null;
    }
    return new RedisNsSeedPayload(seed.entries());
  }

  @Override
  public String description() {
    return "A Redis key namespace (physical key/channel prefix 1|<slotId>| enforced by a Camellia"
        + " proxy) for server-enforced isolation on a shared Redis - use when you need key+channel"
        + " isolation without the 16-db limit; EVAL/MULTI-EXEC work, pub/sub admin queries are"
        + " disabled.";
  }

  @Override
  public String usage() {
    return """
        Acquire example: {"spec": {"category": "redis-ns", "timeoutSeconds": 900, "callerApp": "my-suite", "callerRun": "run-1"}}
        Returns: connection = structured fields (scheme=redis, host/port = the proxy address), urls = redis (no credentials, no /db segment - there is no db) and redisAuth (credentials in the URL userinfo); resourceName = the slotId itself.
        Usage: connect to the proxy with the redis/redisAuth url using username+password (both required - password-only AUTH is rejected outright), keys and channels are your own logical names - the proxy transparently isolates them per slot.
        Notes: no resource entity and no db concept - any non-null precreateResource value (true/false) -> 400; credential groups not supported (non-null requestedCredentials -> 400); DATABASE/SELECT config is inert (answered locally, never switches db); PUBSUB admin queries (CHANNELS/NUMSUB/SHARDCHANNELS/SHARDNUMSUB/NUMPAT) are denied; scripts (EVAL) can enumerate other slots' key NAMES but never read their values (honest boundary).""";
  }
}
