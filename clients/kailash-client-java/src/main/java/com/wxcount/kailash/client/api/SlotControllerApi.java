/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: MIT
 */
package com.wxcount.kailash.client.api;

import com.wxcount.common.rest.ApiClient;
import com.wxcount.kailash.client.KailashClient;
import com.wxcount.kailash.sdk.dto.AcquireRequest;
import com.wxcount.kailash.sdk.dto.ProvisionRequest;
import com.wxcount.kailash.sdk.dto.SnapshotCreateRequest;

@SuppressWarnings("PMD.ExcessiveParameterList")
public class SlotControllerApi implements com.wxcount.kailash.sdk.api.SlotApi {

  private final ApiClient apiClient;

  public SlotControllerApi(KailashClient client) {
    this(client.apiClient());
  }

  public SlotControllerApi(ApiClient apiClient) {
    this.apiClient = apiClient;
  }

  @Override
  public com.wxcount.kailash.sdk.dto.Slot acquire(AcquireRequest acquireRequest) {
    String path = "/api/slots";

    return apiClient.exchange().post(path, acquireRequest, com.wxcount.kailash.sdk.dto.Slot.class);
  }

  @Override
  public void provision(String slotId, ProvisionRequest provisionRequest) {
    String path =
        "/api/slots/{slotId}/provision".replace("{" + "slotId" + "}", String.valueOf(slotId));

    apiClient.exchange().post(path, provisionRequest, Void.class);
  }

  @Override
  public void release(String slotId) {
    String path = "/api/slots/{slotId}".replace("{" + "slotId" + "}", String.valueOf(slotId));

    apiClient.exchange().delete(path, Void.class);
  }

  @Override
  public com.wxcount.kailash.sdk.dto.Snapshot snapshot(
      String slotId, SnapshotCreateRequest snapshotCreateRequest) {
    String path =
        "/api/slots/{slotId}/snapshot".replace("{" + "slotId" + "}", String.valueOf(slotId));

    return apiClient
        .exchange()
        .post(path, snapshotCreateRequest, com.wxcount.kailash.sdk.dto.Snapshot.class);
  }
}
