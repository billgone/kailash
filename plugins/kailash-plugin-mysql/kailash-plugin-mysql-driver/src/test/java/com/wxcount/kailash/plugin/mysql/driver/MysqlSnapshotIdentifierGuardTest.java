/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql.driver;

import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MysqlSnapshotIdentifierGuardTest {

  @Test
  void rejectsBacktick() {
    assertThatThrownBy(
            () ->
                MysqlSnapshotManager.guardSnapshotIdentifier(
                    "evil`db", SlotErrorCode.SNAPSHOT_FAILED, "table name"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("rejects unsafe table name");
  }

  @Test
  void rejectsNul() {
    assertThatThrownBy(
            () ->
                MysqlSnapshotManager.guardSnapshotIdentifier(
                    "evil\0db", SlotErrorCode.RESTORE_FAILED, "table name"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("rejects unsafe");
  }

  @Test
  void rejectsOver64() {
    assertThatThrownBy(
            () ->
                MysqlSnapshotManager.guardSnapshotIdentifier(
                    "a".repeat(65), SlotErrorCode.SNAPSHOT_FAILED, "table name"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("rejects unsafe");
  }

  @Test
  void acceptsNormalName() {
    assertThat(
            MysqlSnapshotManager.guardSnapshotIdentifier(
                "kg-aaaabbbb-it_x", SlotErrorCode.SNAPSHOT_FAILED, "table name"))
        .isEqualTo("kg-aaaabbbb-it_x");
  }

  @Test
  void acceptsQuotedIdentifierCharacters() {
    assertThat(
            MysqlSnapshotManager.guardSnapshotIdentifier(
                "my 'quoted' table", SlotErrorCode.SNAPSHOT_FAILED, "table name"))
        .isEqualTo("my 'quoted' table");
  }
}
