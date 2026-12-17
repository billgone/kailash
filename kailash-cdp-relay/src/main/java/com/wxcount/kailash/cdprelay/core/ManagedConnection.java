/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.core;

interface ManagedConnection {

  String slotId();

  void closeBoth(int code, String reason);
}
