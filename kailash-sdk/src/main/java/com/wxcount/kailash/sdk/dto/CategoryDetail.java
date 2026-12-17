/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/**
 * category detail ({@code GET /api/categories/{category}} response) = {@link CategoryInfo} runtime
 * fields + spec/seed/gauge field introspection + plugin self-description ({@code
 * SpecModule.description()}/{@code usage()}). The single answer to the three meta-questions "which
 * resources exist / which features each has / how to call it".
 *
 * @author kailash-sdk
 * @since 1.0
 */
public record CategoryDetail(
    @JsonProperty("category") String category,
    @JsonProperty("specType") String specType,
    @JsonProperty("supportedVersions") List<String> supportedVersions,
    @JsonProperty("sdkVersion") String sdkVersion,
    @JsonProperty("enabled") boolean enabled,
    @JsonProperty("instanceCount") int instanceCount,
    @JsonProperty("healthyCount") int healthyCount,
    @JsonProperty("totalCapacity") int totalCapacity,
    @JsonProperty("totalUsed") long totalUsed,
    @JsonProperty("specFields") List<SpecFieldDoc> specFields,
    @JsonProperty("seedFields") List<SpecFieldDoc> seedFields,
    @JsonProperty("gaugeFields") List<GaugeFieldDoc> gaugeFields,
    @JsonProperty("description") String description,
    @JsonProperty("usage") String usage) {}
