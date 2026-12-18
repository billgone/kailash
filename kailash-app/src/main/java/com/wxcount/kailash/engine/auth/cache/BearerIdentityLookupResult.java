/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.cache;

public record BearerIdentityLookupResult(BearerIdentity identity, boolean hit) {

  public static BearerIdentityLookupResult of(BearerIdentity identity, boolean hit) {
    return new BearerIdentityLookupResult(identity, hit);
  }
}
