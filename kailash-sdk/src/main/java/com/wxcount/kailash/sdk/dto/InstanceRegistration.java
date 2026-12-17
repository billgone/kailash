/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.Map;

/**
 * instance registration request body ({@code PUT /api/categories/{cat}/instances/{name}};
 * name/category travel in the path and are not duplicated in the body).
 *
 * @param version instance version (optional — null means not declared; when declared it must match
 *     the category's {@code supportedVersions} patterns)
 * @param endpoint access endpoint (required; per-category forms see {@link
 *     InstanceDescriptor#endpoint()})
 * @param managementUrl management-plane address (required only for dual-endpoint resources such as
 *     hatchet; null otherwise)
 * @param adminCredentials instance admin credentials (used by the registration validation chain;
 *     whether it is required is decided by {@code SlotDriver#requiresAdminCredentials()})
 * @param capacity hard per-instance capacity cap (declared side owns the value; the engine
 *     validates {@code capacity ≥ 1} — the driver.maxCapacity() ceiling check retired with the
 *     agent-only topology; required)
 * @param attributes registration extras (extension key-values for the driver's free use; may be
 *     null/empty)
 * @author kailash-sdk
 * @since 1.0
 */
public record InstanceRegistration(
    @JsonProperty("version") String version,
    @JsonProperty("endpoint") @NotBlank String endpoint,
    @JsonProperty("managementUrl") String managementUrl,
    @JsonProperty("adminCredentials") SlotCredentials adminCredentials,
    @JsonProperty("capacity") @NotNull @Min(1) Integer capacity,
    @JsonProperty("attributes") Map<String, String> attributes) {}
