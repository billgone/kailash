/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.minio;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonSubTypes.Type;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * MinIO slot spec (category="minio") — strictly one bucket: a slot uniquely owns one bucket ({@code
 * kg-<group8hex>-<bucket>}), and the permission boundary is the bucket ARNs explicitly enumerated
 * by the group's canned policy.
 *
 * <p>Multi-bucket scenarios = multiple acquires with the same {@code requestedCredentials} (the
 * credential group shares the user/group prefix/policy union); see design doc §3.2/§3.3.
 *
 * <p>A class instead of a record: a record cannot extend the abstract base class {@link SlotSpec}.
 *
 * <p>The nested {@code seed} field carries its own {@link JsonTypeInfo}/{@link JsonSubTypes}: when
 * nested inside acquire, the parent spec is already a concrete type, so deserialization needs no
 * {@code category} discriminator field; {@code defaultImpl=MinioSeedSpec.class} ensures a payload
 * without {@code category} falls back to this class (consistent with redis/pg/es).
 *
 * @author kailash-sdk
 * @since 1.0
 */
@JsonTypeName("minio")
public class MinioSlotSpec extends SlotSpec {

  @Schema(
      description =
          "Required bucket name suffix relative to the group prefix "
              + "(full bucket = kg-<grouphex>-<bucket>); validated at construction.")
  private final String bucket;

  /** Initialization seed (loaded into this slot's bucket at provision; nullable). */
  @Schema(description = "Optional seed: objects put into this slot's bucket at provision.")
  @JsonTypeInfo(
      use = JsonTypeInfo.Id.NAME,
      property = "category",
      defaultImpl = MinioSeedSpec.class)
  @JsonSubTypes(@Type(value = MinioSeedSpec.class, name = "minio"))
  private final MinioSeedSpec seed;

  public MinioSlotSpec(
      @JsonProperty("bucket") String bucket, @JsonProperty("seed") MinioSeedSpec seed) {
    this.bucket = MinioBucketSuffixValidator.validate(bucket, "bucket");
    this.seed = seed;
  }

  @Override
  public String category() {
    return "minio";
  }

  /**
   * Placeholder resource name ({@code minio-bucket-<slotId>}): once driver.acquire succeeds and
   * returns AcquireResult, the engine overwrites it with the final resourceName (minio writes back
   * the full bucket name).
   */
  @Override
  public String resourceName(String slotId) {
    return "minio-bucket-" + slotId;
  }

  /** Bucket name suffix (relative to the group prefix). */
  @JsonProperty("bucket")
  public String bucket() {
    return bucket;
  }

  /**
   * Seed sub-spec (the minio implementation of the polymorphic contract {@link SlotSpec#seed()};
   * JSON property {@code "seed"}, consistent with es/pg/redis).
   */
  @Override
  @JsonProperty("seed")
  public MinioSeedSpec seed() {
    return seed;
  }
}
