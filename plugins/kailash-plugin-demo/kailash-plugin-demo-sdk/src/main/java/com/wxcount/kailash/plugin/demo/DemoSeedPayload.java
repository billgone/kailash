/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.demo;

import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import java.util.List;

/**
 * Consumer content payload for the demo slot (produced by the engine translating {@link
 * DemoSlotSpec}) — demo has no infrastructure, so the seed lands in process memory.
 *
 * @param entries in-memory entries submitted by the consumer
 * @author kailash-sdk
 * @since 0.3.0
 */
@JsonTypeName("demo")
public record DemoSeedPayload(List<String> entries) implements SeedPayload {}
