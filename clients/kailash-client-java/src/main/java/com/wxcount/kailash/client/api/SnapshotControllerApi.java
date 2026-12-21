/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: MIT
 */
package com.wxcount.kailash.client.api;

import com.wxcount.common.rest.ApiClient;
import com.wxcount.kailash.client.KailashClient;

@SuppressWarnings("PMD.ExcessiveParameterList")
public class SnapshotControllerApi implements com.wxcount.kailash.sdk.api.SnapshotApi {

  private final ApiClient apiClient;

  public SnapshotControllerApi(KailashClient client) {
    this(client.apiClient());
  }

  public SnapshotControllerApi(ApiClient apiClient) {
    this.apiClient = apiClient;
  }

  @Override
  public void deleteSnapshot(String snapshotId) {
    String path =
        "/api/snapshots/{snapshotId}".replace("{" + "snapshotId" + "}", String.valueOf(snapshotId));

    apiClient.exchange().delete(path, Void.class);
  }

  @Override
  public void restore(String snapshotId) {
    String path =
        "/api/snapshots/{snapshotId}/restore"
            .replace("{" + "snapshotId" + "}", String.valueOf(snapshotId));

    apiClient.exchange().post(path, null, Void.class);
  }
}
