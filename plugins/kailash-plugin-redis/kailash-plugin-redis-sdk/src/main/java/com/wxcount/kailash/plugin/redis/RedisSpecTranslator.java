/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redis;

import com.wxcount.kailash.sdk.dto.ShellSpec;

/**
 * Translator from the consumer's {@link RedisSlotSpec} to the engine↔driver contract parameters
 * (2026-10-11 privileged-execution consolidation design §2.2/§3.5).
 *
 * <p>redis is an index-based resource (a dbIndex with no suffix) - the shell parameters are only
 * the base-class fields (precreateResource/requestedCredentials/version); content (seed entries)
 * goes into {@link RedisSeedPayload} - executed in phase two over a single connection as the slot's
 * ACL user.
 */
public final class RedisSpecTranslator {
  private RedisSpecTranslator() {}

  /**
   * Shell parameter translation: no suffix, no privilege switch; base-class shell fields are passed
   * through.
   */
  public static ShellSpec toShellSpec(RedisSlotSpec spec) {
    return new ShellSpec(
        null, spec.precreateResource(), spec.requestedCredentials(), spec.version(), null, null);
  }

  /**
   * Content translation: non-empty entries go into {@link RedisSeedPayload}; an empty seed returns
   * {@code null}.
   */
  public static RedisSeedPayload toSeedPayload(RedisSlotSpec spec) {
    return toSeedPayload(spec.seed());
  }

  /**
   * Direct content translation (for the standalone provision channel - entries = the request seed
   * as-is); an empty seed returns {@code null}.
   */
  public static RedisSeedPayload toSeedPayload(RedisSeedSpec seed) {
    if (seed == null || seed.isEmpty()) {
      return null;
    }
    return new RedisSeedPayload(seed.entries());
  }
}
