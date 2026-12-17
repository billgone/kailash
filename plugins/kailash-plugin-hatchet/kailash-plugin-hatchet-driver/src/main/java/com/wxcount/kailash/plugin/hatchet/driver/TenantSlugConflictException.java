/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.hatchet.driver;

public class TenantSlugConflictException extends HatchetManagementException {

  private static final long serialVersionUID = 1L;

  public TenantSlugConflictException(String message) {
    super(message, 400);
  }
}
