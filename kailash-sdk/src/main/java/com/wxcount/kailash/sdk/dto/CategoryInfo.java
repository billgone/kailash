/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/**
 * runtime description of a category (an item of the {@code GET /api/categories} response;
 * kailash/docs/superpowers/specs/2026-08-28-kailash-plugin-arch-improvement-design.md §4.7).
 *
 * @param category discriminator name ({@code @JsonTypeName})
 * @param specType fully qualified class name of the slot spec
 * @param supportedVersions list of resource version patterns supported by the driver (degrades to
 *     an empty list for incomplete deployments where the driver is missing)
 * @param sdkVersion sdk version recorded in the driver jar manifest ({@code null} when missing —
 *     e.g. an incomplete deployment carrying only the sdk jar)
 * @param enabled merged runtime enablement state (in-memory override wins over the env baseline)
 * @param instanceCount number of registered instances of this category (live count from the
 *     instance pool; always 0 for an instanceless category)
 * @param healthyCount number of healthy instances of this category (current value maintained by
 *     probes, live count; DOWN instances count into instanceCount but not into this field)
 * @param totalCapacity sum of the capacity of all registered instances of this category ({@code
 *     sum(ka_instance.capacity)}; capacity observation,
 *     kailash/docs/superpowers/specs/2026-09-04-kailash-capacity-stateless-design.md §6.2; always 0
 *     for instanceless)
 * @param totalUsed total number of slots currently occupied by this category ({@code
 *     count(ka_slot)}; same accounting as the disable defense line — all states including FAILED
 *     occupy a slot, kailash/docs/superpowers/specs/2026-09-04-kailash-capacity-stateless-design.md
 *     D2). {@code totalUsed == totalCapacity} meaning "full" <b>holds only for instance-backed
 *     categories</b>: for an instanceless category totalCapacity is always 0 while totalUsed may be
 *     non-zero (slots are placed without instances), so the two must not be compared directly to
 *     decide fullness
 * @author kailash-sdk
 * @since 1.0
 */
public record CategoryInfo(
    @JsonProperty("category") String category,
    @JsonProperty("specType") String specType,
    @JsonProperty("supportedVersions") List<String> supportedVersions,
    @JsonProperty("sdkVersion") String sdkVersion,
    @JsonProperty("enabled") boolean enabled,
    @JsonProperty("instanceCount") int instanceCount,
    @JsonProperty("healthyCount") int healthyCount,
    @JsonProperty("totalCapacity") int totalCapacity,
    @JsonProperty("totalUsed") long totalUsed) {}
