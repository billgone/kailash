/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redisns;

import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import java.util.List;

/**
 * Consumer content carrier for a redis-ns slot (produced by the engine translating {@link
 * RedisNsSlotSpec}) — seed entries are written into the slot's prefix domain through the proxy with
 * the slot credentials; admin credentials are out of reach by construction.
 *
 * @author kailash-plugin-redis-ns
 * @since 0.5.26
 */
@JsonTypeName("redis-ns")
public record RedisNsSeedPayload(List<RedisNsSeedSpec.SeedEntry> entries) implements SeedPayload {}
