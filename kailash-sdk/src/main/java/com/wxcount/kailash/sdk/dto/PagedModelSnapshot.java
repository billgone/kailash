/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import java.util.List;

/**
 * GET /api/snapshots paged response (VIA_DTO shape: content + page) — target of the java client
 * typeMappings.
 */
public record PagedModelSnapshot(List<Snapshot> content, PageMetadata page) {}
