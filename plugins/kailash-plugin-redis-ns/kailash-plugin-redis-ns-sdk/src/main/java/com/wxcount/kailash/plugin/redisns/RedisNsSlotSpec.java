/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redisns;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonSubTypes.Type;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * redis-ns slot spec (category="redis-ns") — the prefix-isolation form through the Camellia proxy
 * (spec v3.3 §1 (workspace docs/superpowers/specs/2026-11-11-redis-pinned-ns-design.md; "spec §"
 * below refers to the same document): consumer → proxy-b → redis-c; the physical key/channel prefix
 * {@code 1|<slotId>|} is rewritten by the proxy converter).
 *
 * <p>class instead of a record: a record cannot extend the abstract base class {@link SlotSpec}.
 *
 * <p>The nested {@code seed} field carries its own {@link JsonTypeInfo}/{@link JsonSubTypes}: at
 * acquire time the parent spec is already a concrete type, so deserialization needs no {@code
 * category} discriminator field (the acquire payload {@code "seed": { "entries": [...] }} carries
 * no category). {@code defaultImpl=RedisNsSeedSpec.class} guarantees that a missing {@code
 * category} falls back to this class; with a {@code category} present, dispatch goes by subtype.
 *
 * @author kailash-plugin-redis-ns
 * @since 0.5.26
 */
@JsonTypeName("redis-ns")
public class RedisNsSlotSpec extends SlotSpec {

  /**
   * Initialization seed (loaded through the proxy with the slot credentials at provision; keys are
   * logical keys — the proxy converter applies the prefix automatically; nullable).
   */
  @Schema(
      description =
          "Optional seed: logical key/value entries loaded through the proxy at provision.")
  @JsonTypeInfo(
      use = JsonTypeInfo.Id.NAME,
      property = "category",
      defaultImpl = RedisNsSeedSpec.class)
  @JsonSubTypes(@Type(value = RedisNsSeedSpec.class, name = "redis-ns"))
  private final RedisNsSeedSpec seed;

  public RedisNsSlotSpec(@JsonProperty("seed") RedisNsSeedSpec seed) {
    this.seed = seed;
  }

  @Override
  public String category() {
    return "redis-ns";
  }

  /**
   * The resource name is the slotId itself (spec v3.3 §4: the ns resourceName = slotId; non-slotted
   * resource — the driver's {@code pickResourceSlot} always returns empty, so the engine adopts
   * this placeholder name as-is and acquire writes back the same value; no "placeholder →
   * overwrite" two-phase). The physical prefix {@code 1|<slotId>|} never enters the resourceName —
   * it is maintained by the proxy converter and the backend ACL; consumers only ever see logical
   * keys.
   */
  @Override
  public String resourceName(String slotId) {
    return slotId;
  }

  /**
   * Seed sub-spec (the redis-ns implementation of the polymorphic contract {@link SlotSpec#seed()};
   * JSON property {@code "seed"}).
   */
  @Override
  @JsonProperty("seed")
  public RedisNsSeedSpec seed() {
    return seed;
  }
}
