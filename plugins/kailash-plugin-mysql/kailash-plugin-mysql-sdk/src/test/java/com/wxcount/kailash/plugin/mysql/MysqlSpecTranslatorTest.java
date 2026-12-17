/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MysqlSpecTranslatorTest {

  @Test
  void shellParams_mapFieldByField_suffixValidated() {
    MysqlSlotSpec spec = new MysqlSlotSpec("itdb", new MysqlSeedSpec(List.of()), true);
    ShellSpec shell = MysqlSpecTranslator.toShellSpec(spec);
    assertThat(shell.suffix()).isEqualTo("itdb");
    assertThat(shell.createSchemaPrivilege()).isTrue();
  }

  @Test
  void illegalSuffix_rejectedBeforeTouchingShellSpec() {
    MysqlSlotSpec spec =
        new MysqlSlotSpec("Bad;DROP DATABASE x", new MysqlSeedSpec(List.of()), null);
    assertThatThrownBy(() -> MysqlSpecTranslator.toShellSpec(spec))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("suffix");
  }

  @Test
  void seedPayload_carriesSeedSql() {
    MysqlSlotSpec spec =
        new MysqlSlotSpec("db", new MysqlSeedSpec(List.of("CREATE TABLE t(id int)")), null);
    MysqlSeedPayload payload = MysqlSpecTranslator.toSeedPayload(spec);
    assertThat(payload).isNotNull();
    assertThat(payload.seedSql()).containsExactly("CREATE TABLE t(id int)");
  }

  @Test
  void seedPayload_emptySeed_returnsNull() {
    MysqlSlotSpec spec = new MysqlSlotSpec("db", new MysqlSeedSpec(List.of()), null);
    assertThat(MysqlSpecTranslator.toSeedPayload(spec)).isNull();
  }
}
