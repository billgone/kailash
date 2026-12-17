/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.minio.driver;

import java.util.Map;

public record MinioObjectSnapshot(
    byte[] content,
    String contentType,
    Map<String, String> userMetadata,
    Map<String, String> tags) {
  public MinioObjectSnapshot {

    if (userMetadata != null && userMetadata.isEmpty()) {
      userMetadata = null;
    }
    if (tags != null && tags.isEmpty()) {
      tags = null;
    }
  }
}
