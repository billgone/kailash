/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.plugin.mysql.driver.MysqlPluginProperties;
import com.wxcount.kailash.plugin.mysql.driver.MysqlSlotDriver;
import com.wxcount.kailash.plugin.mysql.driver.MysqldumpRunner;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.slot.InMemoryCredentialGroupStore;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MysqlSlotDriverSpiExplicitTest {

  private static final String INSTANCE_NAME = "ut-mysql";

  private static final InstanceHandle INSTANCE_HANDLE =
      new InstanceHandle(
          INSTANCE_NAME,
          "mysql",
          "8.4",
          "jdbc:mysql://ut:3306/",
          null,
          new SlotCredentials("root", "rootpass", null),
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
          new MysqlConnection("mysql", "ut", 3306, "kg-abcdef01-x"),
          INSTANCE_HANDLE);

  private static MysqlSlotDriver newDriver() {
    InstanceCatalog catalog = mock(InstanceCatalog.class);
    when(catalog.require("mysql", INSTANCE_NAME)).thenReturn(INSTANCE_HANDLE);
    return new MysqlSlotDriver(
        catalog,
        new InMemoryCredentialGroupStore(),
        new MysqlPluginProperties(),
        new InMemorySnapshotStore(),
        h -> mock(JdbcTemplate.class),
        req -> {
          throw new AssertionError("not expected");
        },
        instance -> {
          throw new AssertionError("not expected");
        },
        new MysqldumpRunner(
            "mysqldump",
            java.time.Duration.ofSeconds(5),
            pb -> {
              throw new java.io.IOException("mysqldump not expected in this test");
            }));
  }

  @Test
  void restoreCrossNamespace_shell_missingRef_badRequest() {
    assertThatThrownBy(() -> newDriver().restoreCrossNamespace(SHELL, "mysql-snap-nonexistent"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("snapshot does not exist");
  }

  @Test
  void restoreCrossNamespace_seed_isExplicitNoOp() {
    assertThatCode(() -> newDriver().restoreCrossNamespace(SEED, "mysql-snap-whatever"))
        .doesNotThrowAnyException();
  }

  @Test
  void acquireWithSnapshot_crossFailure_tearsDownShellThenRethrows() {
    MysqlSlotDriver spyDriver = spy(newDriver());
    doReturn(new AcquireResult(new SlotCredentials("u", "p", null), "kg-abcdef01-x"))
        .when(spyDriver)
        .acquire(any());
    doNothing().when(spyDriver).deprovision(any());

    assertThatThrownBy(() -> spyDriver.acquireWithSnapshot(SHELL, null, "mysql-snap-nonexistent"))
        .isInstanceOf(BadRequestException.class);

    ArgumentCaptor<ShellRequest> torn = ArgumentCaptor.forClass(ShellRequest.class);
    verify(spyDriver).deprovision(torn.capture());

    assertThat(torn.getValue().slotId()).isEqualTo("slot-1");
    assertThat(torn.getValue().resourceName()).isEqualTo("kg-abcdef01-x");
    assertThat(torn.getValue().slotUsername()).isEqualTo("u");
  }
}
