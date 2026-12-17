/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.minio;

import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.spi.SpecModule;
import java.util.Map;

/** DTO registration for the MinIO plugin. */
public class MinioSpecModule implements SpecModule {
  @Override
  public Class<? extends SlotSpec> slotSpecType() {
    return MinioSlotSpec.class;
  }

  @Override
  public Class<? extends ResourceConnection> connectionType() {
    return MinioConnection.class;
  }

  /**
   * MinIO Java clients reject non-root paths at construction time; liveness is rooted at /. The
   * accepted shape is {@code http(s)://host:port} (lowercase scheme, explicit port 1..65535, no
   * user info, no path/query/fragment beyond a single trailing slash).
   */
  @Override
  public boolean requiresBareHttpEndpoint() {
    return true;
  }

  @Override
  public Map<String, String> urlsOf(ResourceConnection connection, SlotCredentials credentials) {

    return ((MinioConnection) connection).deriveUrls(credentials);
  }

  @Override
  public Class<? extends SeedSpec> seedSpecType() {
    return MinioSeedSpec.class;
  }

  @Override
  public Class<? extends SeedPayload> payloadType() {
    return MinioSeedPayload.class;
  }

  @Override
  public ShellSpec toShellSpec(SlotSpec spec) {
    return MinioSpecTranslator.toShellSpec((MinioSlotSpec) spec);
  }

  @Override
  public SeedPayload toSeedPayload(SlotSpec spec) {
    return MinioSpecTranslator.toSeedPayload((MinioSlotSpec) spec);
  }

  @Override
  public SeedPayload toSeedPayload(SlotSpec persistedSpec, SeedSpec requestSeed) {

    return MinioSpecTranslator.toSeedPayload((MinioSeedSpec) requestSeed);
  }

  @Override
  public String description() {
    return "A MinIO object-storage bucket. Use when you need an isolated S3 bucket (with its own AK/SK) "
        + "for storage tests - one slot = one bucket + a dedicated credential pair authorized at the group "
        + "boundary; for multi-bucket setups acquire multiple times with the same credential group.";
  }

  @Override
  public String usage() {
    return """
        Acquire example: {"spec": {"category": "minio", "bucket": "uploads", "timeoutSeconds": 900, "callerApp": "my-suite", "callerRun": "run-1"}}
        Returns: connection = structured fields (scheme=http, host/port = the S3 API address), urls = http (the instance base URL - MinIO's only key, no Auth variant); resourceName = the bucket name (kg-<group-hex>-uploads), credentials.username/password = the accessKey/secretKey.
        Usage: point your S3 client at the http url with the returned AK/SK and set forcePathStyle: true (path-style addressing - virtual-host style would put the bucket into the hostname); minio-py/minio-js take no full URL - read connection.host/port and pass your bucket (resourceName) separately.
        Notes: bucket is required (bucket-name suffix); precreateResource omitted = credentials only, no bucket created; true = create the bucket; false = do not create it (it is created when provision loads seed); to share credentials across buckets, acquire multiple times with the same requestedCredentials username; seed can load objects.""";
  }
}
