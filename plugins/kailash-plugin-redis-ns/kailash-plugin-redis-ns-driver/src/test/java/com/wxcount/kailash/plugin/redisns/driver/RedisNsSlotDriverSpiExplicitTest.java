/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redisns.driver;

import com.wxcount.kailash.plugin.redisns.InMemorySnapshotStore;
import com.wxcount.kailash.plugin.redisns.RedisNsConnection;
import com.wxcount.kailash.redis.common.CamelliaAdminClient;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import redis.clients.jedis.Jedis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RedisNsSlotDriverSpiExplicitTest {

  private static final String INSTANCE_NAME = "ut-redis-ns";

  private static final InstanceHandle INSTANCE_HANDLE =
      new InstanceHandle(
          INSTANCE_NAME,
          "redis-ns",
          "8",
          "redis://ut-proxy:16401",
          null,
          new SlotCredentials("kailash_ops", "ops-pass", null),
          Map.of());

  private static final ShellRequest SHELL =
      new ShellRequest(
          "slot-1",
          "slot-1",
          null,
          new ShellSpec(null, null, null, null, null, null),
          INSTANCE_HANDLE);

  private static final SeedRequest SEED =
      new SeedRequest(
          "slot-1",
          "slot-1",
          new SlotCredentials("u", "p", null),
          new RedisNsConnection("redis", "ut", 16400),
          INSTANCE_HANDLE);

  private static RedisNsSlotDriver newDriver() {
    InstanceCatalog catalog = mock(InstanceCatalog.class);
    when(catalog.require("redis-ns", INSTANCE_NAME)).thenReturn(INSTANCE_HANDLE);
    return new RedisNsSlotDriver(
        catalog,
        new InMemorySnapshotStore(),
        new RedisNsPluginProperties(),
        h -> mock(Jedis.class),
        h -> mock(CamelliaAdminClient.class),
        endpoint -> mock(Jedis.class));
  }

  @Test
  void pickResourceSlot_alwaysEmpty_nonSlotted() {
    RedisNsSlotDriver driver = newDriver();

    assertThat(driver.pickResourceSlot(List.of())).isEmpty();

    assertThat(driver.pickResourceSlot(List.of("0", "1", "15"))).isEmpty();
  }

  @Test
  void supportsAgent_isFalse() {
    assertThat(newDriver().supportsAgent()).isFalse();
  }

  @Test
  void restoreCrossNamespace_delegatesToSameNamespace() {
    RedisNsSlotDriver spyDriver = spy(newDriver());
    doNothing().when(spyDriver).restoreSameNamespace(any(ShellRequest.class), anyString());
    doNothing().when(spyDriver).restoreSameNamespace(any(SeedRequest.class), anyString());

    spyDriver.restoreCrossNamespace(SHELL, "ref-1");
    spyDriver.restoreCrossNamespace(SEED, "ref-2");

    verify(spyDriver).restoreSameNamespace(SHELL, "ref-1");
    verify(spyDriver).restoreSameNamespace(SEED, "ref-2");
  }

  @Test
  void acquireWithSnapshot_composesAcquireThenCrossSteps() {
    RedisNsSlotDriver spyDriver = spy(newDriver());
    AcquireResult out = new AcquireResult(new SlotCredentials("u", "p", null), "slot-1");
    doReturn(out).when(spyDriver).acquire(any());
    doNothing().when(spyDriver).restoreCrossNamespace(any(ShellRequest.class), anyString());
    doNothing().when(spyDriver).restoreCrossNamespace(any(SeedRequest.class), anyString());

    AcquireResult result = spyDriver.acquireWithSnapshot(SHELL, null, "ref-1");

    assertThat(result).isSameAs(out);
    InOrder order = inOrder(spyDriver);
    order.verify(spyDriver).acquire(any());
    order.verify(spyDriver).restoreCrossNamespace(any(ShellRequest.class), eq("ref-1"));
    order.verify(spyDriver).restoreCrossNamespace(any(SeedRequest.class), eq("ref-1"));
    verify(spyDriver, never()).provision(any(), any());
  }

  @Test
  void restoreSeedSteps_areExplicitNoOps() {
    AtomicInteger adminConnections = new AtomicInteger();
    InstanceCatalog catalog = mock(InstanceCatalog.class);
    RedisNsSlotDriver driver =
        new RedisNsSlotDriver(
            catalog,
            new InMemorySnapshotStore(),
            new RedisNsPluginProperties(),
            h -> {
              adminConnections.incrementAndGet();
              return mock(Jedis.class);
            },
            h -> {
              adminConnections.incrementAndGet();
              return mock(CamelliaAdminClient.class);
            },
            endpoint -> mock(Jedis.class));

    driver.restoreSameNamespace(SEED, "ref-1");
    driver.restoreCrossNamespace(SEED, "ref-2");

    assertThat(adminConnections.get()).isZero();
  }
}
