/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.minio.driver;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.spi.SnapshotNotFoundException;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import com.wxcount.kailash.sdk.spi.SnapshotStoreException;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import io.minio.BucketExistsArgs;
import io.minio.GetObjectArgs;
import io.minio.GetObjectResponse;
import io.minio.GetObjectTagsArgs;
import io.minio.ListObjectsArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.Result;
import io.minio.SetObjectTagsArgs;
import io.minio.StatObjectArgs;
import io.minio.StatObjectResponse;
import io.minio.messages.Item;
import io.minio.messages.Tags;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.core.JacksonException;

@Slf4j
final class MinioSnapshotOps {

  private final SnapshotStore snapshotStore;
  private final MinioPluginProperties properties;

  MinioSnapshotOps(SnapshotStore snapshotStore, MinioPluginProperties properties) {
    this.snapshotStore = snapshotStore;
    this.properties = properties;
  }

  String takeSnapshot(MinioClient dataClient, String bucket, String slotId, String instanceName) {
    String ref = MinioSlotDriver.SNAPSHOT_REF_PREFIX + UUID.randomUUID();
    Map<String, MinioObjectSnapshot> data = new ConcurrentHashMap<>();
    try {
      long totalBytes = 0;
      if (dataClient.bucketExists(BucketExistsArgs.builder().bucket(bucket).build())) {
        for (Result<Item> result :
            dataClient.listObjects(
                ListObjectsArgs.builder().bucket(bucket).recursive(true).build())) {
          Item item = result.get();
          String objectKey = item.objectName();
          StatObjectResponse stat =
              dataClient.statObject(
                  StatObjectArgs.builder().bucket(bucket).object(objectKey).build());
          Map<String, String> userMetadata = userMetadataOf(stat);
          Map<String, String> tags = objectTagsOf(dataClient, bucket, objectKey);
          byte[] content;
          try (GetObjectResponse object =
              dataClient.getObject(
                  GetObjectArgs.builder().bucket(bucket).object(objectKey).build())) {
            content = object.readAllBytes();
          }

          totalBytes += content.length + utf8Size(userMetadata) + utf8Size(tags);
          if (totalBytes > properties.getSnapshotMaxBytes()) {
            throw new InternalErrorException(
                SlotErrorCode.SNAPSHOT_FAILED,
                "minio snapshot exceeds memory limit "
                    + properties.getSnapshotMaxBytes()
                    + " bytes (bucket="
                    + bucket
                    + ", already read "
                    + totalBytes
                    + " bytes) — not silently truncated; raise kailash.plugin.minio.snapshot-max-bytes or reduce data");
          }
          data.put(
              objectKey, new MinioObjectSnapshot(content, stat.contentType(), userMetadata, tags));
        }
      }
      snapshotStore.save(ref, MinioSnapshotCodec.encode(bucket, data));
      log.info(
          "[minio-driver] snapshot ok: slotId={}, instance={}, bucket={}, ref={}, objects={}, bytes={}",
          slotId,
          instanceName,
          bucket,
          ref,
          data.size(),
          totalBytes);
      return ref;
    } catch (Exception e) {

      if (e instanceof InternalErrorException iee
          && iee.getErrorCode() == SlotErrorCode.SNAPSHOT_FAILED) {
        throw iee;
      }
      log.error("[minio-driver] snapshot failed: slotId={}, bucket={}", slotId, bucket, e);
      throw new InternalErrorException(SlotErrorCode.SNAPSHOT_FAILED, e);
    }
  }

  void restoreAll(
      MinioClient slotClient,
      String bucket,
      MinioSnapshotCodec.Decoded decoded,
      String slotId,
      String snapshotRef) {
    Map<String, MinioObjectSnapshot> data = decoded.objects();
    try {
      for (Map.Entry<String, MinioObjectSnapshot> entry : data.entrySet()) {
        restoreObject(slotClient, bucket, entry.getKey(), entry.getValue());
      }
      log.info(
          "[minio-driver] restore (slot step) ok: slotId={}, bucket={}, ref={}, objects={}, identity=slot",
          slotId,
          bucket,
          snapshotRef,
          data.size());
    } catch (Exception e) {
      log.error(
          "[minio-driver] restore (slot step) failed: slotId={}, bucket={}, ref={}",
          slotId,
          bucket,
          snapshotRef,
          e);
      throw new InternalErrorException(SlotErrorCode.RESTORE_FAILED, e);
    }
  }

  @SuppressWarnings("PMD.SignatureDeclareThrowsException")
  @SuppressFBWarnings(
      value = "THROWS_METHOD_THROWS_CLAUSE_BASIC_EXCEPTION",
      justification =
          "minio-java has a wide checked-exception surface; caller wraps uniformly as RESTORE_FAILED")
  void restoreObject(
      MinioClient slotClient, String bucket, String key, MinioObjectSnapshot snapshot)
      throws Exception {
    PutObjectArgs.Builder builder =
        PutObjectArgs.builder().bucket(bucket).object(key).stream(
            new ByteArrayInputStream(snapshot.content()), (long) snapshot.content().length, -1L);
    if (snapshot.contentType() != null) {
      builder.contentType(snapshot.contentType());
    }
    if (snapshot.userMetadata() != null) {
      builder.userMetadata(snapshot.userMetadata());
    }
    slotClient.putObject(builder.build());
    if (snapshot.tags() != null) {
      slotClient.setObjectTags(
          SetObjectTagsArgs.builder().bucket(bucket).object(key).tags(snapshot.tags()).build());
    }
  }

  MinioSnapshotCodec.Decoded decodeSnapshot(String snapshotRef) {
    try {
      return MinioSnapshotCodec.decode(snapshotStore.load(snapshotRef));
    } catch (SnapshotNotFoundException e) {
      throw new BadRequestException(
          SystemErrorCode.INVALID_ARGUMENT, "snapshot does not exist: " + snapshotRef);
    } catch (JacksonException | IllegalStateException | SnapshotStoreException e) {

      throw new InternalErrorException(
          SlotErrorCode.RESTORE_FAILED,
          "snapshot payload corrupt or unreadable, ref=" + snapshotRef,
          e);
    }
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private static Map<String, String> userMetadataOf(StatObjectResponse stat) {

    Map<String, String> out = new LinkedHashMap<>();
    for (Map.Entry<String, String> entry : stat.userMetadata()) {
      out.put(entry.getKey(), entry.getValue());
    }
    return out;
  }

  @SuppressWarnings("PMD.SignatureDeclareThrowsException")
  @SuppressFBWarnings(
      value = "THROWS_METHOD_THROWS_CLAUSE_BASIC_EXCEPTION",
      justification =
          "minio-java has a wide checked-exception surface; caller wraps as SNAPSHOT_FAILED")
  private Map<String, String> objectTagsOf(MinioClient dataClient, String bucket, String objectKey)
      throws Exception {
    Tags tags =
        dataClient.getObjectTags(
            GetObjectTagsArgs.builder().bucket(bucket).object(objectKey).build());
    Map<String, String> map = tags == null ? null : tags.get();
    return map == null ? new LinkedHashMap<>() : map;
  }

  private static long utf8Size(Map<String, String> map) {
    if (map == null) {
      return 0;
    }
    long size = 0;
    for (Map.Entry<String, String> entry : map.entrySet()) {
      size += entry.getKey().getBytes(StandardCharsets.UTF_8).length;
      if (entry.getValue() != null) {
        size += entry.getValue().getBytes(StandardCharsets.UTF_8).length;
      }
    }
    return size;
  }
}
