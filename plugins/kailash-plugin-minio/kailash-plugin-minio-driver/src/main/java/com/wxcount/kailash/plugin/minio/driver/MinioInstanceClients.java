/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.minio.driver;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.plugin.minio.MinioConnection;
import com.wxcount.kailash.sdk.dto.ConnectionUrls;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.slot.CredentialGroupRegistry;
import io.minio.MinioClient;
import io.minio.admin.MinioAdminClient;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Function;

final class MinioInstanceClients {

  record InstanceContext(
      MinioClient dataClient, MinioAdminClient adminClient, CredentialGroupRegistry groups) {}

  static String slotBaseUrl(SeedRequest req) {
    MinioConnection connection = (MinioConnection) req.connection();
    return connection.scheme()
        + "://"
        + ConnectionUrls.hostPort(connection.host(), connection.port());
  }

  static MinioConnection connectionOf(InstanceHandle instance) {
    URI uri;
    try {
      uri = new URI(instance.endpoint());
    } catch (URISyntaxException e) {
      throw badEndpoint(instance.endpoint(), e.getMessage());
    }
    String scheme = uri.getScheme();
    if (!"http".equals(scheme) && !"https".equals(scheme)) {
      throw badEndpoint(instance.endpoint(), "scheme must be http or https");
    }
    if (uri.getHost() == null || uri.getHost().isEmpty()) {
      throw badEndpoint(instance.endpoint(), "missing host");
    }
    if (uri.getPort() < 0) {
      throw badEndpoint(
          instance.endpoint(), "missing port (registered form is http://<host>:<port>)");
    }
    return new MinioConnection(scheme, uri.getHost(), uri.getPort());
  }

  private static BadRequestException badEndpoint(String endpoint, String detail) {
    return new BadRequestException(
        SlotErrorCode.SPEC_FIELD_INVALID,
        "invalid minio instance endpoint: " + detail + ": " + endpoint);
  }

  private final ConcurrentMap<InstanceHandle, MinioClient> dataClientsByInstance =
      new ConcurrentHashMap<>();

  private final ConcurrentMap<InstanceHandle, MinioAdminClient> adminClientsByInstance =
      new ConcurrentHashMap<>();

  private final Function<InstanceHandle, MinioClient> dataClientFactory;

  private final Function<InstanceHandle, MinioAdminClient> adminClientFactory;

  MinioInstanceClients(
      Function<InstanceHandle, MinioClient> dataClientFactory,
      Function<InstanceHandle, MinioAdminClient> adminClientFactory) {
    this.dataClientFactory = dataClientFactory;
    this.adminClientFactory = adminClientFactory;
  }

  MinioClient dataClientFor(InstanceHandle instance) {
    return dataClientsByInstance.computeIfAbsent(instance, k -> dataClientFactory.apply(instance));
  }

  MinioAdminClient adminClientFor(InstanceHandle instance) {
    return adminClientsByInstance.computeIfAbsent(
        instance, k -> adminClientFactory.apply(instance));
  }

  static MinioClient adminDataClient(InstanceHandle instance) {
    SlotCredentials admin = instance.adminCredentials();
    MinioClient client =
        MinioClient.builder()
            .endpoint(instance.endpoint())
            .credentials(admin.username(), admin.password())
            .build();

    client.setTimeout(5_000, 10_000, 10_000);
    return client;
  }

  static MinioAdminClient adminAdminClient(InstanceHandle instance) {
    SlotCredentials admin = instance.adminCredentials();
    MinioAdminClient client =
        MinioAdminClient.builder()
            .endpoint(instance.endpoint())
            .credentials(admin.username(), admin.password())
            .build();

    client.setTimeout(5_000, 10_000, 10_000);
    return client;
  }
}
