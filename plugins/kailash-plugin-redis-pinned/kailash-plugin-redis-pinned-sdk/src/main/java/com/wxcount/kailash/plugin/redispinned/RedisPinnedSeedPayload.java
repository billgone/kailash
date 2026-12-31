/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redispinned;

import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import java.util.List;

/**
 * Consumer content carrier for a redis-pinned slot (produced by the engine translating {@link
 * RedisPinnedSlotSpec} via {@code RedisPinnedSpecModule}) — seed entries are written through the
 * proxy into the routing-pinned db using the slot ACL user; admin credentials are out of reach by
 * construction.
 *
 * @param entries seed entries (key/value/optional TTL)
 * @author kailash-plugin-redis-pinned
 * @since 0.5.26
 */
@JsonTypeName("redis-pinned")
public record RedisPinnedSeedPayload(List<RedisPinnedSeedSpec.SeedEntry> entries)
    implements SeedPayload {}
