/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.cache;

public enum InvalidationReason {
  LOGOUT,
  PASSWORD_CHANGED,
  USER_DELETED,
  PROFILE_UPDATED
}
