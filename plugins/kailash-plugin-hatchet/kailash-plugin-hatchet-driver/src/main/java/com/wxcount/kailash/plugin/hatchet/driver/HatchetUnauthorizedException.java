/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.hatchet.driver;

public class HatchetUnauthorizedException extends HatchetManagementException {

  private static final long serialVersionUID = 1L;

  public HatchetUnauthorizedException(String message) {
    super(message, 401);
  }
}
