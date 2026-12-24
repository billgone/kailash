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

  @Test
  void stripsDefiner_allMysqldumpWrappingShapes() {
    String trigger =
        "/*!50003 CREATE*/ /*!50017 DEFINER=`ku_src1234`@`%`*/ /*!50003 TRIGGER `t_bi` BEFORE"
            + " INSERT ON `t` FOR EACH ROW SET NEW.a = NEW.a + 1 */";
    String procedure =
        "/*!50003 CREATE*/ /*!50020 DEFINER=`ku_src1234`@`%`*/ /*!50003 PROCEDURE `p`(IN i INT)"
            + " BEGIN SELECT i; END */";
    String function =
        "CREATE DEFINER=`root`@`localhost` FUNCTION `f`(i INT) RETURNS INT DETERMINISTIC RETURN i + 1";
    String view =
        "/*!50001 CREATE ALGORITHM=UNDEFINED */\n"
            + "/*!50013 DEFINER=`ku_src1234`@`%` SQL SECURITY DEFINER */\n"
            + "/*!50001 VIEW `v` AS SELECT 1 */";
    String event =
        "/*!50106 CREATE*/ /*!50117 DEFINER=`ku_src1234`@`%`*/ /*!50106 EVENT `e_daily`"
            + " ON SCHEDULE EVERY 1 DAY DO INSERT INTO `t` VALUES (1) */";

    assertThat(MysqlSnapshotDdlRewriter.stripDefiner(trigger))
        .isEqualTo(
            "/*!50003 CREATE*/ /*!50017 */ /*!50003 TRIGGER `t_bi` BEFORE INSERT ON `t`"
                + " FOR EACH ROW SET NEW.a = NEW.a + 1 */");
    assertThat(MysqlSnapshotDdlRewriter.stripDefiner(procedure))
        .isEqualTo(
            "/*!50003 CREATE*/ /*!50020 */ /*!50003 PROCEDURE `p`(IN i INT)"
                + " BEGIN SELECT i; END */");
    assertThat(MysqlSnapshotDdlRewriter.stripDefiner(function))
        .isEqualTo("CREATE  FUNCTION `f`(i INT) RETURNS INT DETERMINISTIC RETURN i + 1");
    assertThat(MysqlSnapshotDdlRewriter.stripDefiner(view))
        .isEqualTo(
            "/*!50001 CREATE ALGORITHM=UNDEFINED */\n"
                + "/*!50013  SQL SECURITY DEFINER */\n"
                + "/*!50001 VIEW `v` AS SELECT 1 */");
    assertThat(MysqlSnapshotDdlRewriter.stripDefiner(event))
        .isEqualTo(
            "/*!50106 CREATE*/ /*!50117 */ /*!50106 EVENT `e_daily` ON SCHEDULE EVERY 1 DAY"
                + " DO INSERT INTO `t` VALUES (1) */");
  }

  @Test
  void stripsDefiner_edgeShapes() {
    assertThat(MysqlSnapshotDdlRewriter.stripDefiner("CREATE TABLE `t` (`id` int)"))
        .isEqualTo("CREATE TABLE `t` (`id` int)");

    assertThat(MysqlSnapshotDdlRewriter.stripDefiner("DEFINER=`a`@`b` DEFINER=`c`@`d` REST"))
        .isEqualTo("  REST");

    assertThat(MysqlSnapshotDdlRewriter.stripDefiner("DEFINER = `we``ird`@`10.0-%` REST"))
        .isEqualTo(" REST");

    assertThat(MysqlSnapshotDdlRewriter.stripDefiner("SELECT `definer` FROM `t`"))
        .isEqualTo("SELECT `definer` FROM `t`");
  }
}
