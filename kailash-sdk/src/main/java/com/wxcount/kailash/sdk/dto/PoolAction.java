/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

/**
 * Physical action performed for a pre-created pool resource through {@code slot.deprovision}.
 *
 * <p>{@code REVOKE} only prevents the old lease from accessing PostgreSQL; {@code RECYCLE} destroys
 * the old generation and creates the supplied next generation; {@code DISCARD} destroys the
 * resource without creating a replacement. Ordinary, non-pooled deprovision requests carry {@code
 * null}.
 *
 * @author kailash-sdk
 */
public enum PoolAction {
  REVOKE,
  RECYCLE,
  DISCARD
}
