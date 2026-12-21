/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: MIT
 */
package com.wxcount.kailash.client.test;

import com.wxcount.common.rest.ApiClient;
import com.wxcount.kailash.client.Credentials;
import com.wxcount.kailash.client.api.SlotControllerApi;
import com.wxcount.kailash.client.api.SnapshotControllerApi;
import com.wxcount.kailash.sdk.dto.AcquireRequest;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.dto.Snapshot;
import java.lang.reflect.Field;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class KailashSlotExtensionTest {

  private static SlotSpec esSpec() {
    return ClientTestSlotSpec.of(KailashSlot.CATEGORY_ELASTICSEARCH);
  }

  private static void injectSlot(KailashSlotExtension extension, KailashSlot slot)
      throws Exception {
    Field field = KailashSlotExtension.class.getDeclaredField("slot");
    field.setAccessible(true);
    field.set(extension, slot);
  }

  @Test
  void forSpec_defaultRestoreEnabled_beforeEachRestores() throws Exception {
    KailashSlotExtension extension =
        KailashSlotExtension.forSpec(
            KailashSlot.DEFAULT_BASE_URL, esSpec(), Credentials.password("root", "it-root-pwd"));
    KailashSlot slot = mock(KailashSlot.class);
    injectSlot(extension, slot);

    extension.beforeEach(mock(ExtensionContext.class));

    verify(slot).restore();
  }

  @Test
  void forSpec_restoreDisabled_beforeEachSkipsRestore() throws Exception {
    KailashSlotExtension extension =
        KailashSlotExtension.forSpec(
            KailashSlot.DEFAULT_BASE_URL,
            esSpec(),
            false,
            Credentials.password("root", "it-root-pwd"));
    KailashSlot slot = mock(KailashSlot.class);
    injectSlot(extension, slot);

    extension.beforeEach(mock(ExtensionContext.class));

    verify(slot, never()).restore();
  }

  @Test
  void forSpec_restoreDisabled_afterAllStillClosesSlot() throws Exception {
    KailashSlotExtension extension =
        KailashSlotExtension.forSpec(
            KailashSlot.DEFAULT_BASE_URL,
            esSpec(),
            false,
            Credentials.password("root", "it-root-pwd"));
    KailashSlot slot = mock(KailashSlot.class);
    injectSlot(extension, slot);

    extension.afterAll(mock(ExtensionContext.class));

    verify(slot).close();
  }

  @Test
  void acquireNow_isIdempotentWhenSlotAlreadySet() throws Exception {
    KailashSlotExtension extension =
        KailashSlotExtension.forSpec(
            KailashSlot.DEFAULT_BASE_URL,
            esSpec(),
            false,
            Credentials.password("root", "it-root-pwd"));
    KailashSlot slot = mock(KailashSlot.class);
    injectSlot(extension, slot);

    extension.acquireNow();

    verify(slot, never()).close();
    assertThat(extension.connection()).isNull();
  }

  @Test
  void beforeAll_isIdempotentWhenAcquireNowAlreadyCalled() throws Exception {
    KailashSlotExtension extension =
        KailashSlotExtension.forSpec(
            KailashSlot.DEFAULT_BASE_URL,
            esSpec(),
            true,
            Credentials.password("root", "it-root-pwd"));

    ApiClient apiClient = mock(ApiClient.class);
    SlotControllerApi slotApi = mock(SlotControllerApi.class);
    SnapshotControllerApi snapshotApi = mock(SnapshotControllerApi.class);
    Slot slotStub =
        new Slot(
            "slot-1",
            "elasticsearch",
            "tenant_demo_kb",
            ClientTestConnection.of("http", "es", 9200),
            Map.of("http", "http://es:9200"),
            new SlotCredentials("elastic", "pw", null),
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            Boolean.TRUE,
            null);
    when(slotApi.acquire(any(AcquireRequest.class))).thenReturn(slotStub);
    when(slotApi.snapshot(eq("slot-1"), any()))
        .thenReturn(
            new Snapshot(
                "snap-1",
                "slot-1",
                Instant.parse("2026-08-08T00:00:00Z"),
                true,
                null,
                null,
                null,
                null));
    KailashSlot slot = KailashSlot.forTesting(apiClient, slotApi, snapshotApi, esSpec());
    injectSlot(extension, slot);

    extension.beforeAll(mock(ExtensionContext.class));

    ArgumentCaptor<AcquireRequest> acquired = ArgumentCaptor.forClass(AcquireRequest.class);
    verify(slotApi).acquire(acquired.capture());
    assertThat(acquired.getValue().spec().category()).isEqualTo(KailashSlot.CATEGORY_ELASTICSEARCH);
    assertThat(extension.urls()).containsExactlyEntriesOf(Map.of("http", "http://es:9200"));
  }

  @Test
  void forSpec_doesNotAcquireBeforeCallback() {
    try (MockedStatic<KailashSlot> slots = mockStatic(KailashSlot.class)) {
      KailashSlotExtension.forSpec(
          KailashSlot.DEFAULT_BASE_URL, esSpec(), Credentials.password("root", "it-root-pwd"));

      slots.verifyNoInteractions();
    }
  }

  @Test
  void beforeAll_acquiresWithCredentials() {
    KailashSlot slot = mock(KailashSlot.class);
    try (MockedStatic<KailashSlot> slots = mockStatic(KailashSlot.class)) {
      slots
          .when(
              () ->
                  KailashSlot.acquire(
                      any(String.class), any(SlotSpec.class), any(Credentials.class)))
          .thenReturn(slot);
      KailashSlotExtension extension =
          KailashSlotExtension.forSpec(
              KailashSlot.DEFAULT_BASE_URL, esSpec(), Credentials.password("root", "it-root-pwd"));

      extension.beforeAll(mock(ExtensionContext.class));

      ArgumentCaptor<Credentials> credentials = ArgumentCaptor.forClass(Credentials.class);
      slots.verify(
          () -> KailashSlot.acquire(any(String.class), any(SlotSpec.class), credentials.capture()));
      assertThat(credentials.getValue().kind()).isEqualTo("password");
    }
  }

  @Test
  void acquireNow_acquiresWithCredentials() {
    KailashSlot slot = mock(KailashSlot.class);
    try (MockedStatic<KailashSlot> slots = mockStatic(KailashSlot.class)) {
      slots
          .when(
              () ->
                  KailashSlot.acquire(
                      any(String.class), any(SlotSpec.class), any(Credentials.class)))
          .thenReturn(slot);
      KailashSlotExtension extension =
          KailashSlotExtension.forSpec(
              KailashSlot.DEFAULT_BASE_URL, esSpec(), Credentials.password("root", "it-root-pwd"));

      extension.acquireNow();

      ArgumentCaptor<Credentials> credentials = ArgumentCaptor.forClass(Credentials.class);
      slots.verify(
          () -> KailashSlot.acquire(any(String.class), any(SlotSpec.class), credentials.capture()));
      assertThat(credentials.getValue().kind()).isEqualTo("password");
    }
  }

  @Test
  void forSpecWithoutSnapshot_beforeAllUsesAcquireWithoutSnapshot() {
    KailashSlot slot = mock(KailashSlot.class);
    try (MockedStatic<KailashSlot> slots = mockStatic(KailashSlot.class)) {
      slots
          .when(
              () ->
                  KailashSlot.acquireWithoutSnapshot(
                      any(String.class), any(SlotSpec.class), any(Credentials.class)))
          .thenReturn(slot);
      KailashSlotExtension extension =
          KailashSlotExtension.forSpecWithoutSnapshot(
              KailashSlot.DEFAULT_BASE_URL, esSpec(), Credentials.token("tok-1"));

      extension.beforeAll(mock(ExtensionContext.class));

      slots.verify(
          () ->
              KailashSlot.acquireWithoutSnapshot(
                  any(String.class), any(SlotSpec.class), any(Credentials.class)));
      assertThat(extension.slot()).isSameAs(slot);
    }
  }

  @Test
  void afterAll_closesSlotAndResetsToNull_allowsReacquire() throws Exception {
    KailashSlotExtension extension =
        KailashSlotExtension.forSpec(
            KailashSlot.DEFAULT_BASE_URL, esSpec(), Credentials.password("root", "it-root-pwd"));
    KailashSlot slot = mock(KailashSlot.class);
    injectSlot(extension, slot);

    assertThat(extension.slot()).isSameAs(slot);

    extension.afterAll(mock(ExtensionContext.class));

    verify(slot).close();

    assertThat(extension.slot()).isNull();
    assertThat(extension.connection()).isNull();
    assertThat(extension.urls()).isNull();
  }

  @Test
  void afterAll_thenBeforeAll_reacquiresFreshSlot() throws Exception {

    ApiClient apiClient = mock(ApiClient.class);
    SlotControllerApi slotApi = mock(SlotControllerApi.class);
    SnapshotControllerApi snapshotApi = mock(SnapshotControllerApi.class);
    Slot slotStub =
        new Slot(
            "slot-1",
            "elasticsearch",
            "tenant_demo_kb",
            ClientTestConnection.of("http", "es", 9200),
            Map.of("http", "http://es:9200"),
            new SlotCredentials("elastic", "pw", null),
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            Boolean.TRUE,
            null);
    when(slotApi.acquire(any(AcquireRequest.class))).thenReturn(slotStub);
    when(slotApi.snapshot(eq("slot-1"), any()))
        .thenReturn(
            new Snapshot(
                "snap-1",
                "slot-1",
                Instant.parse("2026-08-08T00:00:00Z"),
                true,
                null,
                null,
                null,
                null));
    KailashSlot slot = KailashSlot.forTesting(apiClient, slotApi, snapshotApi, esSpec());

    KailashSlotExtension extension =
        KailashSlotExtension.forSpec(
            KailashSlot.DEFAULT_BASE_URL,
            esSpec(),
            true,
            Credentials.password("root", "it-root-pwd"));
    injectSlot(extension, slot);
    assertThat(extension.urls()).containsExactlyEntriesOf(Map.of("http", "http://es:9200"));

    extension.afterAll(mock(ExtensionContext.class));

    verify(slotApi).release("slot-1");
    verify(apiClient).close();

    assertThat(extension.slot()).isNull();
    assertThat(extension.connection()).isNull();
    assertThat(extension.urls()).isNull();
  }
}
