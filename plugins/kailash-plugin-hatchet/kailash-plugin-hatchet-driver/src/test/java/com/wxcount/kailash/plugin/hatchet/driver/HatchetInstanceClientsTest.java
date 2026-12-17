/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.hatchet.driver;

import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class HatchetInstanceClientsTest {

  private static final InstanceHandle HANDLE =
      new InstanceHandle(
          "ut-hatchet",
          "hatchet",
          null,
          "hatchet:7077",
          "http://hatchet:8888",
          new SlotCredentials("admin@example.com", "secret", null),
          Map.of());

  private static final InstanceHandle HANDLE2 =
      new InstanceHandle(
          "ut-hatchet-2",
          "hatchet",
          null,
          "hatchet:7077",
          "http://hatchet2:8888",
          new SlotCredentials("admin@example.com", "secret", null),
          Map.of());

  @Test
  void close_closesCachedAdminClients_continuesOnFailure() throws Exception {
    HatchetAdminClient a1 = mock(HatchetAdminClient.class);
    HatchetAdminClient a2 = mock(HatchetAdminClient.class);
    HatchetAdminClient probe = mock(HatchetAdminClient.class);
    org.mockito.Mockito.doThrow(new java.io.IOException("already closed")).when(a1).close();
    HatchetInstanceClients clients =
        new HatchetInstanceClients(h -> h.equals(HANDLE) ? a1 : a2, h -> probe);

    clients.adminFor(HANDLE);
    clients.adminFor(HANDLE2);
    clients.probeFor(HANDLE);

    assertThatCode(clients::close).doesNotThrowAnyException();

    verify(a1).close();
    verify(a2).close();
    verify(probe).close();
  }
}
