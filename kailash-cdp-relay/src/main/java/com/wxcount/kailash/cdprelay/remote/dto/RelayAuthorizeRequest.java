/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.remote.dto;

import jakarta.validation.constraints.NotBlank;

public record RelayAuthorizeRequest(@NotBlank String slotId) {}
