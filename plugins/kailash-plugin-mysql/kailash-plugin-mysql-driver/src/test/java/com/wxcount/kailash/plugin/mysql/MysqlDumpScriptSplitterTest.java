/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql;

import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.plugin.mysql.driver.MysqlDumpScriptSplitter;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MysqlDumpScriptSplitterTest {

  @Test
  void split_plainStatements_commentsDropped() {
    String script =
        """
        -- Table structure for table `t`
        DROP TABLE IF EXISTS `t`;
        /*!40101 SET @saved_cs_client = @@character_set_client */;
        CREATE TABLE `t` (`id` int NOT NULL);
        """;

    assertThat(MysqlDumpScriptSplitter.split(script))
        .containsExactly(
            "DROP TABLE IF EXISTS `t`",
            "/*!40101 SET @saved_cs_client = @@character_set_client */",
            "CREATE TABLE `t` (`id` int NOT NULL)");
  }

  @Test
  void split_delimiterSwitch_routineBodyKeptWhole() {
    String script =
        """
        DELIMITER ;;
        CREATE DEFINER=`root`@`%` PROCEDURE `count_orders`(IN cid INT)
        BEGIN
          SELECT COUNT(*) FROM `orders` WHERE customer_id = cid;
          SELECT 1;
        END;;
        DELIMITER ;
        SET @x = 1;
        """;
    assertThat(MysqlDumpScriptSplitter.split(script))
        .containsExactly(
            "CREATE DEFINER=`root`@`%` PROCEDURE `count_orders`(IN cid INT)\nBEGIN\n"
                + "  SELECT COUNT(*) FROM `orders` WHERE customer_id = cid;\n  SELECT 1;\nEND",
            "SET @x = 1");
  }

  @Test
  void split_conditionalCommentTrigger_blockKeptWhole() {
    String script =
        """
        DELIMITER ;;
        /*!50003 SET SESSION SQL_MODE="" */;;
        /*!50003 CREATE*/ /*!50020 DEFINER=`root`@`%`*/ /*!50003 TRIGGER `orders_bi` BEFORE INSERT ON `orders` FOR EACH ROW
        BEGIN
          SET NEW.amount = NEW.amount;
        END */;;
        DELIMITER ;
        """;
    List<String> statements = MysqlDumpScriptSplitter.split(script);
    assertThat(statements).hasSize(2);
    assertThat(statements.get(0)).isEqualTo("/*!50003 SET SESSION SQL_MODE=\"\" */");
    assertThat(statements.get(1))
        .startsWith("/*!50003 CREATE*/")
        .contains("TRIGGER `orders_bi`")
        .endsWith("END */");
  }

  @Test
  void split_quotedDelimitersAndComments_areLiteral() {
    String script =
        """
        SET @a = 'a;b--c#d';
        SET @b = "x;y";
        CREATE TABLE `we;ird` (`c` int COMMENT 'not--comment');
        SET @c = 'it''s;fine';
        SET @d = 'back\\slash;ok';
        """;
    assertThat(MysqlDumpScriptSplitter.split(script))
        .containsExactly(
            "SET @a = 'a;b--c#d'",
            "SET @b = \"x;y\"",
            "CREATE TABLE `we;ird` (`c` int COMMENT 'not--comment')",
            "SET @c = 'it''s;fine'",
            "SET @d = 'back\\slash;ok'");
  }

  @Test
  void split_delimiterMidStatement_failsFast() {
    assertThatThrownBy(() -> MysqlDumpScriptSplitter.split("SET @x = 1\nDELIMITER ;;\n"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("mid-statement");
  }

  @Test
  void split_delimiterWithoutToken_failsFast() {
    assertThatThrownBy(() -> MysqlDumpScriptSplitter.split("DELIMITER \nSET @x = 1;\n"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("without a token");
  }

  @Test
  void split_emptyAndCommentOnly_yieldsNothing() {
    assertThat(MysqlDumpScriptSplitter.split("")).isEmpty();
    assertThat(MysqlDumpScriptSplitter.split("-- nothing here\n/* block */\n")).isEmpty();

    assertThat(MysqlDumpScriptSplitter.split("--\ttab comment\nSELECT 1;\n"))
        .containsExactly("SELECT 1");
  }

  @Test
  void split_doubleDashFollowedByNonWhitespace_isExpression() {
    assertThat(MysqlDumpScriptSplitter.split("SELECT 1--1;\n")).containsExactly("SELECT 1--1");
  }

  @Test
  void split_unclosedQuote_consumesToEof_executionSurfacesError() {

    assertThat(MysqlDumpScriptSplitter.split("SELECT 'never closed;\nSELECT 2;\n"))
        .containsExactly("SELECT 'never closed;\nSELECT 2;");
  }

  @Test
  void split_trailingFragmentWithoutDelimiter_stillEmitted() {
    assertThat(MysqlDumpScriptSplitter.split("SELECT 1")).containsExactly("SELECT 1");
  }

  @Test
  void isTriggerDefinition_requiresBothKeywords() {
    assertThat(
            MysqlDumpScriptSplitter.isTriggerDefinition(
                "/*!50003 CREATE*/ /*!50003 TRIGGER `t_bi` BEFORE INSERT ON `t` FOR EACH ROW SET @x = 1 */"))
        .isTrue();
    assertThat(
            MysqlDumpScriptSplitter.isTriggerDefinition(
                "CREATE TRIGGER `t_bi` BEFORE INSERT ON `t` FOR EACH ROW SET @x = 1"))
        .isTrue();

    assertThat(
            MysqlDumpScriptSplitter.isTriggerDefinition(
                "CREATE TABLE `t` (`c` int) COMMENT='trigger table'"))
        .isFalse();
    assertThat(MysqlDumpScriptSplitter.isTriggerDefinition("CREATE TABLE `t` (`c` int)")).isFalse();
  }
}
