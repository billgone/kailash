/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import com.fasterxml.jackson.annotation.JsonTypeInfo;

/**
 * marker interface for consumer content (2026-10-11 privileged-execution consolidation design §2.2)
 * — the sole carrier of seed/structure definitions; subclasses live in the plugin sdks ({@code
 * PgSeedPayload}, {@code EsSeedPayload}, {@code MinioSeedPayload}, {@code RedisSeedPayload}, {@code
 * RabbitmqSeedPayload}) and the core contains no resource semantics at all.
 *
 * <p>This interface only draws a type boundary: {@code SeedRequest} (slot credential context) +
 * {@code SeedPayload} (content) are the complete parameters of phase two — no matter what a content
 * subclass carries, it <b>cannot reach</b> the admin credentials or the instance handle at compile
 * time (those two live only in {@code ShellRequest}). The core sdk holds no subclass list — a new
 * plugin simply implements this interface in its own sdk, zero core diff.
 *
 * <p>Polymorphic serialization uses Jackson {@link JsonTypeInfo} with the same {@code category}
 * discriminator convention as {@link SlotSpec}/{@code SeedSpec} (agent-only C2 Task 3 wire
 * contract): the control plane serializes a translated payload (the dispatcher's {@code seed} key)
 * with the category discriminator on the wire, and the agent side deserializes it back to the
 * concrete subclass — a mapper that has registered the plugin subtype (via the {@code SpecModule}
 * report sheet) restores the typed object. Implementations must carry {@code @JsonTypeName} with
 * their category id.
 *
 * @author kailash-sdk
 * @since 0.3.0
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "category")
public interface SeedPayload {}
