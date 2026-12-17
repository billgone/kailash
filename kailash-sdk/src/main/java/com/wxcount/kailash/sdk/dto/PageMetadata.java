/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

/**
 * Spring Data VIA_DTO paging metadata (number starts at 0) — shape of the page field in the GET
 * /api/slots and GET /api/snapshots responses.
 */
public record PageMetadata(int size, int number, long totalElements, long totalPages) {}
