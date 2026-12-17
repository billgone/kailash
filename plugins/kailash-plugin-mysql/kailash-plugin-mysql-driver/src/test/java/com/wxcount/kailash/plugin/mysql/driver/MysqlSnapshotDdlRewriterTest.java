/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql.driver;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MysqlSnapshotDdlRewriterTest {

  private static final String DDL =
      "CREATE TABLE `kg-aaaabbbb-src`.`t` (`id` int NOT NULL);\n"
          + "ALTER TABLE `kg-aaaabbbb-src`.`child` ADD CONSTRAINT fk1 FOREIGN KEY (`pid`) "
          + "REFERENCES `kg-aaaabbbb-src`.`parent` (`id`);\n"
          + "CREATE VIEW `v` AS SELECT * FROM `kg-aaaabbbb-src`.`t`;\n"
          + "CREATE VIEW `v2` AS SELECT * FROM `v` WHERE `x` IN (SELECT `kg-aaaabbbb-src`.`t`.`id` FROM `kg-aaaabbbb-src`.`t`);\n";

  @Test
  void rewritesAllBackquotedOccurrences() {
    String out = MysqlSnapshotDdlRewriter.rewrite(DDL, "kg-aaaabbbb-src", "kg-ccccdddd-dst");
    assertThat(out).doesNotContain("kg-aaaabbbb-src");

    assertThat(out.indexOf("`kg-ccccdddd-dst`.`t`")).isGreaterThan(0);
    assertThat(out).contains("REFERENCES `kg-ccccdddd-dst`.`parent`");
    assertThat(out).contains("SELECT `kg-ccccdddd-dst`.`t`.`id` FROM `kg-ccccdddd-dst`.`t`");
  }

  @Test
  void unrelatedDatabaseNamesUntouched() {
    String out = MysqlSnapshotDdlRewriter.rewrite(DDL, "kg-00000000-other", "kg-ccccdddd-dst");
    assertThat(out).isEqualTo(DDL);
  }
}
