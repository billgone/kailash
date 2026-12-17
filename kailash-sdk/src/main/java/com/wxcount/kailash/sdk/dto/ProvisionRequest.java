/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;

/**
 * provision request body (seed spec only; Task 14
 * (kailash/docs/superpowers/plans/2026-08-07-kailash-pg-driver-and-lifecycle-hardening.md) wired
 * into the provision endpoint).
 *
 * <p>Used by the endpoint that provisions an already ALLOCATED slot on its own: the HTTP body of
 * the provision endpoint is this DTO
 * (kailash/docs/superpowers/specs/2026-08-07-kailash-pg-driver-and-lifecycle-hardening-design.md
 * §3.2). Its fields accept only the seed subset (the shell is already built and provisioning must
 * not touch shell-building fields — {@code indexName} / {@code schemaName} / {@code indexConfig}
 * etc. are not part of this DTO).
 *
 * <p>Validation (jakarta.validation): when {@code spec} is non-null, {@code @Valid} triggers nested
 * validation (dispatched to the concrete subclass by the spec's {@code category}).
 *
 * @author kailash-sdk
 * @since 1.0
 */
public record ProvisionRequest(@Valid @JsonProperty("spec") SeedSpec spec) {}
