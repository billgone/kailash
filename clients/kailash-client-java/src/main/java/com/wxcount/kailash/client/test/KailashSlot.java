/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: MIT
 */
package com.wxcount.kailash.client.test;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.rest.ApiClient;
import com.wxcount.kailash.client.Credentials;
import com.wxcount.kailash.client.KailashClient;
import com.wxcount.kailash.client.api.SlotControllerApi;
import com.wxcount.kailash.client.api.SnapshotControllerApi;
import com.wxcount.kailash.sdk.dto.AcquireRequest;
import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.dto.Snapshot;
import com.wxcount.kailash.sdk.dto.SnapshotCreateRequest;
import java.io.IOException;
import java.util.Map;
import org.apache.hc.core5.util.Timeout;

public final class KailashSlot implements AutoCloseable {

  public static final String DEFAULT_BASE_URL = "http://localhost:18080";

  public static final String CATEGORY_ELASTICSEARCH = "elasticsearch";

  public static final String CATEGORY_POSTGRESQL = "postgresql";

  public static final String CATEGORY_HATCHET = "hatchet";

  private final ApiClient apiClient;
  private final SlotControllerApi slotApi;
  private final SnapshotControllerApi snapshotApi;
  private final Slot slot;
  private final Snapshot snapshot;

  private KailashSlot(
      ApiClient apiClient,
      SlotControllerApi slotApi,
      SnapshotControllerApi snapshotApi,
      Slot slot,
      Snapshot snapshot) {
    this.apiClient = apiClient;
    this.slotApi = slotApi;
    this.snapshotApi = snapshotApi;
    this.slot = slot;
    this.snapshot = snapshot;
  }

  public static KailashSlot acquire(String baseUrl, SlotSpec spec, Credentials credentials) {
    return assemble(baseUrl, KailashSlot::buildWith, spec, credentials);
  }

  public static KailashSlot acquireWithoutSnapshot(
      String baseUrl, SlotSpec spec, Credentials credentials) {
    return assemble(baseUrl, KailashSlot::acquireOnly, spec, credentials);
  }

  @SuppressWarnings("PMD.CloseResource")
  private static KailashSlot assemble(
      String baseUrl, SlotAssembler terminal, SlotSpec spec, Credentials credentials) {

    KailashClient client =
        KailashClient.builder(baseUrl, credentials).timeout(Timeout.ofSeconds(30)).build();
    try {
      ApiClient apiClient = client.apiClient();
      SlotControllerApi slotApi = new SlotControllerApi(client);
      SnapshotControllerApi snapshotApi = new SnapshotControllerApi(client);
      return terminal.complete(apiClient, slotApi, snapshotApi, spec);
    } catch (RuntimeException | Error e) {
      try {
        client.close();
      } catch (IOException closeException) {
        e.addSuppressed(closeException);
      }
      throw e;
    }
  }

  @FunctionalInterface
  private interface SlotAssembler {

    KailashSlot complete(
        ApiClient apiClient,
        SlotControllerApi slotApi,
        SnapshotControllerApi snapshotApi,
        SlotSpec spec);
  }

  static KailashSlot forTestingWithoutSnapshot(
      ApiClient apiClient,
      SlotControllerApi slotApi,
      SnapshotControllerApi snapshotApi,
      SlotSpec spec) {
    return acquireOnly(apiClient, slotApi, snapshotApi, spec);
  }

  private static KailashSlot acquireOnly(
      ApiClient apiClient,
      SlotControllerApi slotApi,
      SnapshotControllerApi snapshotApi,
      SlotSpec spec) {
    Slot slot = slotApi.acquire(new AcquireRequest(spec));
    if (slot.connection() == null) {

      throw new AssertionError("Kailash acquire response is missing connection, slot=" + slot);
    }
    return new KailashSlot(apiClient, slotApi, snapshotApi, slot, null);
  }

  static KailashSlot forTesting(
      ApiClient apiClient,
      SlotControllerApi slotApi,
      SnapshotControllerApi snapshotApi,
      SlotSpec spec) {
    return buildWith(apiClient, slotApi, snapshotApi, spec);
  }

  private static KailashSlot buildWith(
      ApiClient apiClient,
      SlotControllerApi slotApi,
      SnapshotControllerApi snapshotApi,
      SlotSpec spec) {
    Slot slot = slotApi.acquire(new AcquireRequest(spec));
    if (slot.connection() == null) {

      throw new AssertionError("Kailash acquire response is missing connection, slot=" + slot);
    }
    Snapshot snapshot = slotApi.snapshot(slot.slotId(), SnapshotCreateRequest.DEFAULT);
    if (snapshot.snapshotId() == null || snapshot.snapshotId().isBlank()) {
      throw new AssertionError(
          "Kailash snapshot response is missing snapshotId, snapshot=" + snapshot);
    }
    return new KailashSlot(apiClient, slotApi, snapshotApi, slot, snapshot);
  }

  public void restore() {
    if (snapshot == null) {

      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "this slot was obtained via acquireWithoutSnapshot (no snapshot), restore() is unavailable——"
              + "ITs that need restore should use the standard KailashSlot.acquire / KailashSlotExtension.forSpec path");
    }
    snapshotApi.restore(snapshot.snapshotId());
  }

  @Override
  public void close() throws Exception {

    try (apiClient) {
      slotApi.release(slot.slotId());
    }
  }

  public Slot slot() {
    return slot;
  }

  public ResourceConnection connection() {
    return slot.connection();
  }

  public Map<String, String> urls() {
    return slot.urls();
  }

  public SlotCredentials credentials() {
    return slot.credentials();
  }

  public String resourceName() {
    return slot.resourceName();
  }

  public Snapshot snapshot() {
    return snapshot;
  }
}
