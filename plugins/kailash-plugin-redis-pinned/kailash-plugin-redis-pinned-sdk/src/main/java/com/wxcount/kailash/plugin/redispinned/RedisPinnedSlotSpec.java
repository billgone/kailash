/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redispinned;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonSubTypes.Type;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * redis-pinned slot spec (category="redis-pinned") — the db-pinned form routed through the Camellia
 * proxy: the consumer endpoint is the proxy data plane and the db is pinned by routing and cannot
 * be SELECTed (spec = workspace docs/superpowers/specs/2026-11-11-redis-pinned-ns-design.md §7).
 *
 * <p>class instead of a record: a record cannot extend the abstract base class {@link SlotSpec}.
 * Structure follows the {@code RedisSlotSpec} precedent — only a seed field (slotted resource, no
 * suffix / privilege toggle; a non-empty base-class requestedCredentials/precreateResource is
 * rejected with 400 by the driver).
 *
 * <p>The nested {@code seed} field carries its own {@link JsonTypeInfo}/{@link JsonSubTypes}: at
 * acquire time the parent spec is already a concrete type, so deserialization needs no {@code
 * category} discriminator field; {@code defaultImpl=RedisPinnedSeedSpec.class} guarantees that a
 * missing {@code category} falls back to this class.
 *
 * @author kailash-plugin-redis-pinned
 * @since 0.5.26
 */
@JsonTypeName("redis-pinned")
public class RedisPinnedSlotSpec extends SlotSpec {

  /**
   * Initialization seed (loaded through the proxy with the slot credentials into the routing-pinned
   * db at provision; nullable).
   */
  @Schema(description = "Optional seed: key/value entries loaded through the proxy at provision.")
  @JsonTypeInfo(
      use = JsonTypeInfo.Id.NAME,
      property = "category",
      defaultImpl = RedisPinnedSeedSpec.class)
  @JsonSubTypes(@Type(value = RedisPinnedSeedSpec.class, name = "redis-pinned"))
  private final RedisPinnedSeedSpec seed;

  public RedisPinnedSlotSpec(@JsonProperty("seed") RedisPinnedSeedSpec seed) {
    this.seed = seed;
  }

  @Override
  public String category() {
    return "redis-pinned";
  }

  /**
   * Placeholder resource name ({@code redis-pinned-db-<slotId>}): before calling driver.acquire the
   * engine placement side picks the dbIndex via {@code pickResourceSlot} and overwrites the
   * resourceName (slotted form, same as the direct redis category); this placeholder name remains
   * visible only on crash-leftover rows from a failed acquire.
   */
  @Override
  public String resourceName(String slotId) {
    return "redis-pinned-db-" + slotId;
  }

  /**
   * Seed sub-spec (the redis-pinned implementation of the polymorphic contract {@link
   * SlotSpec#seed()}; JSON property {@code "seed"}).
   */
  @Override
  @JsonProperty("seed")
  public RedisPinnedSeedSpec seed() {
    return seed;
  }
}
