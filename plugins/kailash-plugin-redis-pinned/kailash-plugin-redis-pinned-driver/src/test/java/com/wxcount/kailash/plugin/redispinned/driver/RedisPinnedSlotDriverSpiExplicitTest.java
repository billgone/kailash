/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redispinned.driver;

import com.wxcount.kailash.plugin.redispinned.RedisPinnedConnection;
import com.wxcount.kailash.redis.common.CamelliaAdminClient;
import com.wxcount.kailash.redis.common.CamelliaInstanceAttributes;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import redis.clients.jedis.Jedis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RedisPinnedSlotDriverSpiExplicitTest {

  private static final String INSTANCE_NAME = "ut-redis-b";

  private static final InstanceHandle INSTANCE_HANDLE =
      new InstanceHandle(
          INSTANCE_NAME,
          "redis-pinned",
          "8",
          "redis://ut:16400",
          null,
          new SlotCredentials("default", "pw", null),
          Map.of(
              CamelliaInstanceAttributes.BACKEND_URL, "redis://backend:6379",
              CamelliaInstanceAttributes.CAMELLIA_ADMIN_BASE_URL, "http://proxy-a:8081",
              CamelliaInstanceAttributes.CAMELLIA_ADMIN_API_KEY, "ut-key",
              CamelliaInstanceAttributes.HELPER_PASSWORD, "ut-helper"));

  private static final ShellRequest SHELL =
      new ShellRequest(
          "slot-1", "3", null, new ShellSpec(null, null, null, null, null, null), INSTANCE_HANDLE);

  private static final SeedRequest SEED =
      new SeedRequest(
          "slot-1",
          "3",
          new SlotCredentials("u", "p", null),
          new RedisPinnedConnection("redis", "ut", 16400, 3),
          INSTANCE_HANDLE);

  private static RedisPinnedSlotDriver newDriver() {
    InstanceCatalog catalog = mock(InstanceCatalog.class);
    when(catalog.require("redis-pinned", INSTANCE_NAME)).thenReturn(INSTANCE_HANDLE);
    return new RedisPinnedSlotDriver(
        catalog,
        new InMemorySnapshotStore(),
        new RedisPinnedPluginProperties(),
        h -> mock(Jedis.class),
        h -> mock(CamelliaAdminClient.class));
  }

  @Test
  void restoreCrossNamespace_delegatesToSameNamespace() {
    RedisPinnedSlotDriver spyDriver = spy(newDriver());
    doNothing().when(spyDriver).restoreSameNamespace(any(ShellRequest.class), anyString());
    doNothing().when(spyDriver).restoreSameNamespace(any(SeedRequest.class), anyString());

    spyDriver.restoreCrossNamespace(SHELL, "ref-1");
    spyDriver.restoreCrossNamespace(SEED, "ref-2");

    verify(spyDriver).restoreSameNamespace(SHELL, "ref-1");
    verify(spyDriver).restoreSameNamespace(SEED, "ref-2");
  }

  @Test
  void acquireWithSnapshot_composesAcquireThenCrossSteps() {
    RedisPinnedSlotDriver spyDriver = spy(newDriver());
    AcquireResult out = new AcquireResult(new SlotCredentials("u", "p", null), "3");
    doReturn(out).when(spyDriver).acquire(any());
    doNothing().when(spyDriver).restoreCrossNamespace(any(ShellRequest.class), anyString());
    doNothing().when(spyDriver).restoreCrossNamespace(any(SeedRequest.class), anyString());

    AcquireResult result = spyDriver.acquireWithSnapshot(SHELL, null, "ref-1");

    assertThat(result).isSameAs(out);
    InOrder order = inOrder(spyDriver);
    order.verify(spyDriver).acquire(any());
    order
        .verify(spyDriver)
        .restoreCrossNamespace(any(ShellRequest.class), org.mockito.ArgumentMatchers.eq("ref-1"));
    order
        .verify(spyDriver)
        .restoreCrossNamespace(any(SeedRequest.class), org.mockito.ArgumentMatchers.eq("ref-1"));
    verify(spyDriver, never()).provision(any(), any());
  }
}
