/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * gauge key documentation (an item of the {@code gaugeFields} component of {@code GET
 * /api/categories/{category}} detail) — declared by each plugin's {@code SpecModule#gaugeFields()},
 * describing the resource-watermark keys the driver fills into {@code InstanceHealth#gauges} during
 * probing. Not a reuse of {@link SpecFieldDoc}: gauge values are always {@code long} (no jsonType
 * enumeration) and have no requiredness concept.
 *
 * @param name gauge key (e.g. {@code connections} / {@code connections_limit} for PG)
 * @param description what the key measures and its visibility scope
 * @author kailash-sdk
 * @since 1.0
 */
public record GaugeFieldDoc(
    @JsonProperty("name") String name, @JsonProperty("description") String description) {}
