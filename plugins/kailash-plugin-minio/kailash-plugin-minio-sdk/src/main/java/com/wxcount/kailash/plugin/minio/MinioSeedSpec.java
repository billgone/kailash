/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.minio;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * MinIO seed spec (category="minio"): all entries are loaded into this slot's bucket (strictly one
 * bucket, so entries carry no bucket field).
 *
 * <p>A class instead of a record: a record cannot extend the abstract base class {@link SeedSpec}.
 *
 * @author kailash-sdk
 * @since 1.0
 */
@JsonTypeName("minio")
public class MinioSeedSpec extends SeedSpec {

  @Schema(description = "Objects put into this slot's bucket at provision (bucket implied).")
  private final List<Entry> entries;

  public MinioSeedSpec(@JsonProperty("entries") List<Entry> entries) {
    this.entries = entries == null ? List.of() : entries;
  }

  @Override
  public String category() {
    return "minio";
  }

  @Override
  public int seedEntryCount() {
    return entries.size();
  }

  @Override
  public boolean isEmpty() {
    return entries.isEmpty();
  }

  @JsonProperty("entries")
  public List<Entry> entries() {
    return entries;
  }

  /**
   * A single seed entry.
   *
   * @param objectKey required; the object key
   * @param content required; the object content bytes
   * @param contentType optional; null → minio-java's default application/octet-stream
   */
  public record Entry(String objectKey, byte[] content, String contentType) {
    public Entry {
      if (objectKey == null || objectKey.isEmpty()) {
        throw new BadRequestException(
            SlotErrorCode.SPEC_FIELD_INVALID, "objectKey must not be empty");
      }
      if (content == null) {
        throw new BadRequestException(SlotErrorCode.SPEC_FIELD_INVALID, "content must not be null");
      }
    }
  }
}
