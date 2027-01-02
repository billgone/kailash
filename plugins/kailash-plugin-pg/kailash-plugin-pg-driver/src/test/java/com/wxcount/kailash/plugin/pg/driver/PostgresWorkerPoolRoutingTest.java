/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg.driver;

import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.PoolAction;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.slot.CredentialGroupMembership;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class PostgresWorkerPoolRoutingTest {

  @Test
  void discardWithAddressRotationUsesWorkerPoolsForBothHandlesAndNeverAdmin() {
    InstanceHandle current = handle("jdbc:postgresql://new:5432/kailash");
    InstanceHandle old = handle("jdbc:postgresql://old:5432/kailash");
    AtomicInteger adminCalls = new AtomicInteger();
    AtomicInteger workerCalls = new AtomicInteger();
    PostgresSlotDriver driver =
        driver(
            current,
            h -> {
              adminCalls.incrementAndGet();
              return mock(JdbcTemplate.class);
            },
            h -> {
              workerCalls.incrementAndGet();
              return mock(JdbcTemplate.class);
            });

    driver.deprovisionPool(
        new ShellRequest(
            "worker-routing",
            "kp_old",
            "kp_old_role",
            new ShellSpec("app", true, null, "18", false, null),
            current,
            null,
            null,
            null,
            PoolAction.DISCARD,
            "pool-resource",
            1L,
            2L,
            "kp_next",
            "kp_next_role",
            "next-secret",
            old.endpoint(),
            null));

    assertThat(adminCalls).hasValue(0);
    assertThat(workerCalls).hasValue(2);
  }

  private static PostgresSlotDriver driver(
      InstanceHandle handle,
      Function<InstanceHandle, JdbcTemplate> admin,
      Function<InstanceHandle, JdbcTemplate> worker) {
    return new PostgresSlotDriver(
        mock(InstanceCatalog.class),
        mock(CredentialGroupMembership.class),
        new PgPluginProperties(),
        mock(SnapshotStore.class),
        admin,
        h -> mock(JdbcTemplate.class),
        worker,
        req -> null,
        PgSnapshotManager.defaultSchemaDdlSource(new PgPluginProperties()),
        new SimpleMeterRegistry());
  }

  private static InstanceHandle handle(String endpoint) {
    return new InstanceHandle(
        "worker-routing",
        "postgresql",
        "18",
        endpoint,
        null,
        new SlotCredentials("kailash", "secret", null),
        Map.of());
  }
}
