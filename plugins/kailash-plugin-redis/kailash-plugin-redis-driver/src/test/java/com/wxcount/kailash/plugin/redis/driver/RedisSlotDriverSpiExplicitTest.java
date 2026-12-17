/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redis.driver;

import com.wxcount.kailash.plugin.redis.InMemorySnapshotStore;
import com.wxcount.kailash.plugin.redis.RedisConnection;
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
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RedisSlotDriverSpiExplicitTest {

  private static final String INSTANCE_NAME = "ut-redis";

  private static final InstanceHandle INSTANCE_HANDLE =
      new InstanceHandle(INSTANCE_NAME, "redis", "8", "redis://ut:6379", null, null, Map.of());

  private static final ShellRequest SHELL =
      new ShellRequest(
          "slot-1", "3", null, new ShellSpec(null, null, null, null, null, null), INSTANCE_HANDLE);

  private static final SeedRequest SEED =
      new SeedRequest(
          "slot-1",
          "3",
          new SlotCredentials("u", "p", null),
          new RedisConnection("redis", "ut", 6379, 3, null),
          INSTANCE_HANDLE);

  private static RedisSlotDriver newDriver() {
    InstanceCatalog catalog = mock(InstanceCatalog.class);
    when(catalog.require("redis", INSTANCE_NAME)).thenReturn(INSTANCE_HANDLE);
    return new RedisSlotDriver(
        catalog, new InMemorySnapshotStore(), new RedisPluginProperties(), h -> mock(Jedis.class));
  }

  @Test
  void restoreCrossNamespace_delegatesToSameNamespace() {
    RedisSlotDriver spyDriver = spy(newDriver());
    doNothing().when(spyDriver).restoreSameNamespace(any(ShellRequest.class), anyString());
    doNothing().when(spyDriver).restoreSameNamespace(any(SeedRequest.class), anyString());

    spyDriver.restoreCrossNamespace(SHELL, "ref-1");
    spyDriver.restoreCrossNamespace(SEED, "ref-2");

    verify(spyDriver).restoreSameNamespace(SHELL, "ref-1");
    verify(spyDriver).restoreSameNamespace(SEED, "ref-2");
  }

  @Test
  void acquireWithSnapshot_composesAcquireThenCrossSteps() {
    RedisSlotDriver spyDriver = spy(newDriver());
    AcquireResult out = new AcquireResult(new SlotCredentials("u", "p", null), "3");
    doReturn(out).when(spyDriver).acquire(any());
    doNothing().when(spyDriver).restoreCrossNamespace(any(ShellRequest.class), anyString());
    doNothing().when(spyDriver).restoreCrossNamespace(any(SeedRequest.class), anyString());

    AcquireResult result = spyDriver.acquireWithSnapshot(SHELL, null, "ref-1");

    assertThat(result).isSameAs(out);
    InOrder order = inOrder(spyDriver);
    order.verify(spyDriver).acquire(same(SHELL));
    order.verify(spyDriver).restoreCrossNamespace(any(ShellRequest.class), eq("ref-1"));
    order.verify(spyDriver).restoreCrossNamespace(any(SeedRequest.class), eq("ref-1"));

    verify(spyDriver, never()).provision( any(), any());

  }
}
