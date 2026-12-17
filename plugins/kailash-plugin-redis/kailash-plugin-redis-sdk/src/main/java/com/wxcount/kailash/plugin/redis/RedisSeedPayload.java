/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redis;

import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import java.util.List;

/**
 * Carrier for the consumer-declared content of a Redis slot (produced by the engine translating
 * {@link RedisSlotSpec}) - seed entries are written to this db over a connection as the slot's ACL
 * user; admin credentials are out of reach at the type level.
 */
@JsonTypeName("redis")
public record RedisSeedPayload(List<RedisSeedSpec.SeedEntry> entries) implements SeedPayload {}
