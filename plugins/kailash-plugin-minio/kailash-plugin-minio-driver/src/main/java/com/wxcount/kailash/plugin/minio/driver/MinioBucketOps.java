/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.minio.driver;

import com.wxcount.kailash.plugin.minio.MinioSeedSpec;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import io.minio.BucketExistsArgs;
import io.minio.ListObjectsArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.RemoveBucketArgs;
import io.minio.RemoveObjectsArgs;
import io.minio.Result;
import io.minio.messages.DeleteRequest;
import io.minio.messages.Item;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;

final class MinioBucketOps {

  private MinioBucketOps() {}

  @SuppressWarnings("PMD.SignatureDeclareThrowsException")
  static boolean seedBucket(
      MinioClient dataClient, String bucket, List<MinioSeedSpec.Entry> entries) throws Exception {
    boolean created = ensureBucket(dataClient, bucket);
    for (MinioSeedSpec.Entry entry : entries) {
      PutObjectArgs.Builder builder =
          PutObjectArgs.builder().bucket(bucket).object(entry.objectKey()).stream(
              new ByteArrayInputStream(entry.content()), (long) entry.content().length, -1L);
      if (entry.contentType() != null) {
        builder.contentType(entry.contentType());
      }
      dataClient.putObject(builder.build());
    }
    return created;
  }

  @SuppressWarnings("PMD.SignatureDeclareThrowsException")
  @SuppressFBWarnings(
      value = "THROWS_METHOD_THROWS_CLAUSE_BASIC_EXCEPTION",
      justification =
          "minio-java has a wide checked-exception surface; the uniform Exception surface is caught by callers and wrapped as PROVISION_FAILED/RESTORE_FAILED")
  static boolean ensureBucket(MinioClient dataClient, String bucket) throws Exception {
    if (!dataClient.bucketExists(BucketExistsArgs.builder().bucket(bucket).build())) {
      dataClient.makeBucket(MakeBucketArgs.builder().bucket(bucket).build());
      return true;
    }
    return false;
  }

  @SuppressWarnings("PMD.SignatureDeclareThrowsException")
  @SuppressFBWarnings(
      value = "THROWS_METHOD_THROWS_CLAUSE_BASIC_EXCEPTION",
      justification =
          "minio-java has a wide checked-exception surface; callers wrap uniformly as DEPROVISION_FAILED/SNAPSHOT/RESTORE")
  static void emptyBucket(MinioClient dataClient, String bucket) throws Exception {
    List<DeleteRequest.Object> objects = new ArrayList<>();
    for (Result<Item> result :
        dataClient.listObjects(ListObjectsArgs.builder().bucket(bucket).recursive(true).build())) {
      objects.add(new DeleteRequest.Object(result.get().objectName()));
    }
    if (objects.isEmpty()) {
      return;
    }
    for (Result<io.minio.messages.DeleteResult.Error> result :
        dataClient.removeObjects(
            RemoveObjectsArgs.builder().bucket(bucket).objects(objects).build())) {
      result.get();
    }
  }

  @SuppressWarnings("PMD.SignatureDeclareThrowsException")
  static void emptyAndRemoveBucket(MinioClient dataClient, String bucket) throws Exception {
    if (!dataClient.bucketExists(BucketExistsArgs.builder().bucket(bucket).build())) {
      return;
    }
    emptyBucket(dataClient, bucket);
    dataClient.removeBucket(RemoveBucketArgs.builder().bucket(bucket).build());
  }
}
