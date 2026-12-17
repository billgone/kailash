/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: MIT
 */
package com.wxcount.kailash.client;

import com.wxcount.common.rest.ApiClient;

public final class KailashApiClient {

  private KailashApiClient() {

  }

  public static ApiClient.Builder builder() {
    return ApiClient.builder().serializer(KailashClientJacksonSerializer.INSTANCE);
  }
}
