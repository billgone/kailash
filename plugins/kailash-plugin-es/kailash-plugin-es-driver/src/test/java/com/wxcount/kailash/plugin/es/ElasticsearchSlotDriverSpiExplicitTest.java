/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.es;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import com.wxcount.kailash.plugin.es.driver.ElasticsearchSlotDriver;
import com.wxcount.kailash.plugin.es.driver.EsPluginProperties;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import com.wxcount.kailash.test.InMemoryCredentialGroupMembership;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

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

class ElasticsearchSlotDriverSpiExplicitTest {

  private static final String INSTANCE_NAME = "ut-es";

  private static final InstanceHandle INSTANCE_HANDLE =
      new InstanceHandle(
          INSTANCE_NAME,
          "elasticsearch",
          "9.4.2",
          "http://ut:9200",
          null,
          new SlotCredentials("elastic", "pw", null),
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
          new EsConnection("http", "ut", 9200),
          INSTANCE_HANDLE);

  private static ElasticsearchSlotDriver newDriver() {
    InstanceCatalog catalog = mock(InstanceCatalog.class);
    when(catalog.require("elasticsearch", INSTANCE_NAME)).thenReturn(INSTANCE_HANDLE);
    return new ElasticsearchSlotDriver(
        catalog,
        new InMemoryCredentialGroupMembership(),
        new EsPluginProperties(),
        new InMemorySnapshotStore(),
        h -> mock(ElasticsearchClient.class),
        h -> mock(ExecutorService.class));
  }

  @Test
  void restoreCrossNamespace_delegatesToSameNamespace() {
    ElasticsearchSlotDriver spyDriver = spy(newDriver());
    doNothing().when(spyDriver).restoreSameNamespace(any(ShellRequest.class), anyString());
    doNothing().when(spyDriver).restoreSameNamespace(any(SeedRequest.class), anyString());

    spyDriver.restoreCrossNamespace(SHELL, "ref-1");
    spyDriver.restoreCrossNamespace(SEED, "ref-2");

    verify(spyDriver).restoreSameNamespace(SHELL, "ref-1");
    verify(spyDriver).restoreSameNamespace(SEED, "ref-2");
  }

  @Test
  void acquireWithSnapshot_composesAcquireThenCrossSteps() {
    ElasticsearchSlotDriver spyDriver = spy(newDriver());
    AcquireResult out = new AcquireResult(new SlotCredentials("u", "p", null), "kg-abcdef01-x");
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
