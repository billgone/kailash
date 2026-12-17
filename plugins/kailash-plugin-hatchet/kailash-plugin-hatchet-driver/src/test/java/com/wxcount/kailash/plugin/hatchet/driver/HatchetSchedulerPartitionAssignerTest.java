/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.hatchet.driver;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.zaxxer.hikari.HikariDataSource;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class HatchetSchedulerPartitionAssignerTest {

  private static final String INSTANCE_NAME = "ut-hatchet";

  private static final InstanceHandle HANDLE =
      new InstanceHandle(
          INSTANCE_NAME,
          "hatchet",
          null,
          "hatchet:7077",
          "http://hatchet:8888",
          new SlotCredentials("admin@example.com", "secret", null),
          Map.of(
              HatchetSchedulerPartitionAssigner.ATTR_META_PG_JDBC_URL,
              "jdbc:postgresql://localhost:5432/hatchet",
              HatchetSchedulerPartitionAssigner.ATTR_META_PG_USERNAME,
              "kailash",
              HatchetSchedulerPartitionAssigner.ATTR_META_PG_PASSWORD,
              "kailash"));

  @Test
  void productionMetaPgPool_missingAttributes_failsFast() {
    InstanceHandle noMetaPg =
        new InstanceHandle(
            INSTANCE_NAME,
            "hatchet",
            null,
            "hatchet:7077",
            "http://hatchet:8888",
            new SlotCredentials("admin@example.com", "secret", null),
            Map.of());

    assertThatThrownBy(() -> HatchetSchedulerPartitionAssigner.productionMetaPgPool(noMetaPg))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("metaPgJdbcUrl")
        .hasMessageContaining("scheduler partition assignment");
  }

  @Test
  void close_metaPgCloseFails_warnsAndContinues() throws Exception {
    HikariDataSource hikari = mock(HikariDataSource.class);
    doThrow(new IllegalStateException("pool close boom")).when(hikari).close();
    HatchetSchedulerPartitionAssigner assigner = new HatchetSchedulerPartitionAssigner(h -> hikari);

    assigner.metaPgFor(HANDLE);

    assertThatCode(assigner::close).doesNotThrowAnyException();
    verify(hikari).close();
  }

  @Test
  void close_nonHikariDataSource_skippedNoThrow() {
    javax.sql.DataSource plain = mock(javax.sql.DataSource.class);
    HatchetSchedulerPartitionAssigner assigner = new HatchetSchedulerPartitionAssigner(h -> plain);

    assigner.metaPgFor(HANDLE);

    assertThatCode(assigner::close).doesNotThrowAnyException();

    verifyNoInteractions(plain);
  }

  @Test
  void productionMetaPgPool_fullTrio_buildsPoolWithoutPreconnect() {
    javax.sql.DataSource pool = HatchetSchedulerPartitionAssigner.productionMetaPgPool(HANDLE);

    assertThat(pool).isInstanceOf(com.zaxxer.hikari.HikariDataSource.class);
    ((com.zaxxer.hikari.HikariDataSource) pool).close();
  }
}
