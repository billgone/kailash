/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.minio.driver;

import com.wxcount.kailash.plugin.minio.InMemorySnapshotStore;
import com.wxcount.kailash.plugin.minio.MinioConnection;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import com.wxcount.kailash.test.InMemoryCredentialGroupMembership;
import io.minio.MinioClient;
import io.minio.RemoveObjectsArgs;
import io.minio.admin.MinioAdminClient;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MinioSlotDriverSpiExplicitTest {

  private static final String INSTANCE_NAME = "ut-minio";

  private static final InstanceHandle INSTANCE_HANDLE =
      new InstanceHandle(
          INSTANCE_NAME,
          "minio",
          null,
          "http://ut:9000",
          null,
          new SlotCredentials("root", "root-secret", null),
          Map.of());

  private static final ShellRequest SHELL =
      new ShellRequest(
          "slot-1",
          "kg-abcdef01-x",
          null,
          new ShellSpec(null, null, null, null, null, null),
          INSTANCE_HANDLE);

  private static final SeedRequest SEED =
      new SeedRequest(
          "slot-1",
          "kg-abcdef01-x",
          new SlotCredentials("u", "p", null),
          new MinioConnection("http", "127.0.0.1", 1),
          INSTANCE_HANDLE);

  private static final String REF = "minio-snap-ut-cross";

  private InstanceCatalog catalog;
  private MinioClient dataClient;
  private InMemorySnapshotStore snapshotStore;
  private MinioSlotDriver driver;

  @BeforeEach
  void setUp() {
    catalog = mock(InstanceCatalog.class);
    when(catalog.require("minio", INSTANCE_NAME)).thenReturn(INSTANCE_HANDLE);
    dataClient = mock(MinioClient.class);
    snapshotStore = new InMemorySnapshotStore();
    driver =
        new MinioSlotDriver(
            catalog,
            new InMemoryCredentialGroupMembership(),
            new MinioPluginProperties(),
            snapshotStore,
            h -> dataClient,
            h -> mock(MinioAdminClient.class));
  }

  private void seedSnapshotPayload() {
    snapshotStore.save(
        REF,
        MinioSnapshotCodec.encode(
            "kg-abcdef01-src",
            Map.of(
                "a.txt",
                new MinioObjectSnapshot(
                    "v1".getBytes(StandardCharsets.UTF_8), "text/plain", null, null))));
  }

  @Test
  void restoreCrossNamespace_shell_sharesSameNamespaceAdminStep() throws Exception {
    seedSnapshotPayload();

    io.minio.messages.Item stale = mock(io.minio.messages.Item.class);
    when(stale.objectName()).thenReturn("stale");
    when(dataClient.listObjects(any(io.minio.ListObjectsArgs.class)))
        .thenAnswer(inv -> List.of(new io.minio.Result<>(stale)));
    when(dataClient.removeObjects(any(RemoveObjectsArgs.class))).thenAnswer(inv -> List.of());

    driver.restoreCrossNamespace(SHELL, REF);

    ArgumentCaptor<RemoveObjectsArgs> cleared = ArgumentCaptor.forClass(RemoveObjectsArgs.class);
    verify(dataClient).removeObjects(cleared.capture());
    assertThat(cleared.getValue().bucket()).isEqualTo(SHELL.resourceName());
  }

  @Test
  void restoreCrossNamespace_seed_sharesSameNamespaceSlotStep() {
    seedSnapshotPayload();

    assertThatThrownBy(() -> driver.restoreCrossNamespace(SEED, REF))
        .isInstanceOf(com.wxcount.common.exception.InternalErrorException.class)
        .extracting(e -> ((com.wxcount.common.exception.InternalErrorException) e).getErrorCode())
        .isEqualTo(SlotErrorCode.RESTORE_FAILED);
  }

  @Test
  void acquireWithSnapshot_restoreFailure_tearsDownShellThenRethrows() {
    seedSnapshotPayload();
    MinioSlotDriver spyDriver = spy(driver);
    doReturn(
            new AcquireResult(
                new SlotCredentials("u", "p", null),
                "kg-abcdef01-x",
                new MinioConnection("http", "127.0.0.1", 1)))
        .when(spyDriver)
        .acquire(any());
    doNothing().when(spyDriver).deprovision(any());

    assertThatThrownBy(() -> spyDriver.acquireWithSnapshot(SHELL, null, REF))
        .isInstanceOf(com.wxcount.common.exception.InternalErrorException.class);
    ArgumentCaptor<ShellRequest> torn = ArgumentCaptor.forClass(ShellRequest.class);
    verify(spyDriver).deprovision(torn.capture());

    assertThat(torn.getValue().slotId()).isEqualTo("slot-1");
    assertThat(torn.getValue().resourceName()).isEqualTo("kg-abcdef01-x");
    assertThat(torn.getValue().slotUsername()).isEqualTo("u");
  }
}
