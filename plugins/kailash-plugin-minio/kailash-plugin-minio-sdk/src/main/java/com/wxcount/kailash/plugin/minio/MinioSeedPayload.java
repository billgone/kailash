/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.minio;

import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import java.util.List;

/**
 * Consumer content payload for the MinIO slot (produced by the engine translating {@link
 * MinioSlotSpec}) — object entries are put with the slot's group credentials (policy scoped to this
 * bucket); the admin credential is out of reach by construction.
 */
@JsonTypeName("minio")
public record MinioSeedPayload(List<MinioSeedSpec.Entry> entries) implements SeedPayload {}
