/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PgSpecTranslatorTest {

  @Test
  void shellParams_mapFieldByField_suffixValidated() {
    PgSlotSpec spec = new PgSlotSpec("it_suffix", new PgSeedSpec(List.of()), true);
    ShellSpec shell = PgSpecTranslator.toShellSpec(spec);
    assertThat(shell.suffix()).isEqualTo("it_suffix");
    assertThat(shell.createSchemaPrivilege()).isTrue();
    assertThat(shell.precreateResource()).isNull();
  }

  @Test
  void illegalSuffix_rejectedBeforeTouchingShellSpec() {
    PgSlotSpec spec = new PgSlotSpec("bad;drop table x", new PgSeedSpec(List.of()), true);
    assertThatThrownBy(() -> PgSpecTranslator.toShellSpec(spec))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("is invalid: PG unquoted identifiers must match");
  }

  @Test
  void baseShellFields_passThrough() {
    PgSlotSpec spec = new PgSlotSpec("s", new PgSeedSpec(List.of()), null);
    spec.setPrecreateResource(true);
    spec.setRequestedCredentials(new SlotCredentials("grp-user", "grp-pass", null));
    spec.setVersion("16");
    ShellSpec shell = PgSpecTranslator.toShellSpec(spec);
    assertThat(shell.precreateResource()).isTrue();
    assertThat(shell.requestedCredentials()).isEqualTo(spec.requestedCredentials());
    assertThat(shell.version()).isEqualTo("16");
  }

  @Test
  void seedPayload_carriesSeedSql() {
    PgSlotSpec spec = new PgSlotSpec("s", new PgSeedSpec(List.of("CREATE TABLE t(id int)")), null);
    PgSeedPayload payload = PgSpecTranslator.toSeedPayload(spec);
    assertThat(payload).isNotNull();
    assertThat(payload.seedSql()).containsExactly("CREATE TABLE t(id int)");
  }

  @Test
  void seedPayload_emptySeed_returnsNull() {
    PgSlotSpec spec = new PgSlotSpec("s", new PgSeedSpec(List.of()), null);
    assertThat(PgSpecTranslator.toSeedPayload(spec)).isNull();
  }
}
