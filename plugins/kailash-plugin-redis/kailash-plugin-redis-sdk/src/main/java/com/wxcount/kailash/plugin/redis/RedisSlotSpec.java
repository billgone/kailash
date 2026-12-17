/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redis;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonSubTypes.Type;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Redis slot spec (category="redis").
 *
 * <p>class instead of a record: a record cannot extend the abstract base class {@link SlotSpec}.
 *
 * <p>The nested {@code seed} field carries its own {@link JsonTypeInfo}/{@link JsonSubTypes}: at
 * acquire time the parent spec is already a concrete type, so deserialization needs no {@code
 * category} discriminator field (the acquire payload {@code "seed": { "entries": [...] }} carries
 * no category). {@code defaultImpl=RedisSeedSpec.class} guarantees that a missing {@code category}
 * falls back to this class; with a {@code category} present, dispatch goes by subtype.
 *
 * @author kailash-sdk
 * @since 1.0
 */
@JsonTypeName("redis")
public class RedisSlotSpec extends SlotSpec {

  /** Initialization seed (loaded into Redis at provision; nullable). */
  @Schema(description = "Optional seed: key/value entries loaded into the db at provision.")
  @JsonTypeInfo(
      use = JsonTypeInfo.Id.NAME,
      property = "category",
      defaultImpl = RedisSeedSpec.class)
  @JsonSubTypes(@Type(value = RedisSeedSpec.class, name = "redis"))
  private final RedisSeedSpec seed;

  public RedisSlotSpec(@JsonProperty("seed") RedisSeedSpec seed) {
    this.seed = seed;
  }

  @Override
  public String category() {
    return "redis";
  }

  /**
   * Placeholder resource name ({@code redis-db-<slotId>}): once driver.acquire succeeds and returns
   * an AcquireResult, the engine overwrites it with the final resourceName (Redis writes back the
   * dbIndex).
   */
  @Override
  public String resourceName(String slotId) {
    return "redis-db-" + slotId;
  }

  /**
   * Seed sub-spec (the redis implementation of the polymorphic contract {@link SlotSpec#seed()};
   * JSON property {@code "seed"}, consistent with es/pg/demo).
   */
  @Override
  @JsonProperty("seed")
  public RedisSeedSpec seed() {
    return seed;
  }
}
