/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redispinned;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * redis-pinned seed spec (category="redis-pinned") — key/value entries are loaded through the proxy
 * with the slot credentials into the routing-pinned db.
 *
 * <p>class instead of a record: a record cannot extend the abstract base class {@link SeedSpec}.
 * Entry shape identical to the direct {@code redis} category's {@code RedisSeedSpec.SeedEntry}
 * (key/value/ttlSeconds); the two categories differ in isolation form (direct vs through the
 * proxy), so each sdk holds its own copy and neither depends on the other.
 *
 * @author kailash-plugin-redis-pinned
 * @since 0.5.26
 */
@JsonTypeName("redis-pinned")
public class RedisPinnedSeedSpec extends SeedSpec {

  @Schema(description = "Key/value entries loaded through the proxy at provision.")
  private final List<SeedEntry> entries;

  public RedisPinnedSeedSpec(@JsonProperty("entries") List<SeedEntry> entries) {
    this.entries = entries == null ? List.of() : entries;
  }

  @Override
  public String category() {
    return "redis-pinned";
  }

  @Override
  public int seedEntryCount() {
    return entries.size();
  }

  @Override
  public boolean isEmpty() {
    return entries().isEmpty();
  }

  @JsonProperty("entries")
  public List<SeedEntry> entries() {
    return entries;
  }

  /**
   * A single seed entry.
   *
   * @param key required, the key name (keys pass through the proxy unchanged — pinned rewrites
   *     channels only)
   * @param value required, the value as a byte array
   * @param ttlSeconds optional, expiry in seconds; null = no expiry
   */
  public record SeedEntry(String key, byte[] value, Long ttlSeconds) {
    public SeedEntry {
      if (key == null || key.isEmpty()) {
        throw new BadRequestException(SlotErrorCode.SPEC_FIELD_INVALID, "key must not be blank");
      }
      if (value == null) {
        throw new BadRequestException(SlotErrorCode.SPEC_FIELD_INVALID, "value must not be null");
      }
    }
  }
}
