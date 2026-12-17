/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql;

import com.mysql.cj.conf.ConnectionUrlParser;
import com.mysql.cj.jdbc.Driver;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import java.sql.DriverPropertyInfo;
import java.sql.SQLException;
import java.util.Properties;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MysqlJdbcAuthUrlContractTest {

  @Test
  void jdbcAuthUrl_connectTimeParser_readsCredentialsFromUserinfo() {
    MysqlConnection connection = new MysqlConnection("mysql", "ut", 3306, "kg-abcdef01-it_x");
    SlotCredentials credentials = new SlotCredentials("ku_abcdef01", "pass-synthetic-1", null);
    String url = connection.deriveUrls(credentials).get("jdbcAuth");

    assertThat(url)
        .as("jdbcAuth = userinfo 形态（设计 §3.3——MySQL 的两个带密键都用 userinfo）")
        .isEqualTo("jdbc:mysql://ku_abcdef01:pass-synthetic-1@ut:3306/kg-abcdef01-it_x");

    ConnectionUrlParser parser = ConnectionUrlParser.parseConnectionString(url);
    assertThat(parser.getHosts()).as("单 host 注册形态").hasSize(1);
    assertThat(parser.getHosts().get(0).getUser())
        .as("Connector/J 连接期解析从 URL userinfo 读出 user")
        .isEqualTo("ku_abcdef01");
    assertThat(parser.getHosts().get(0).getPassword())
        .as("Connector/J 连接期解析从 URL userinfo 读出 password")
        .isEqualTo("pass-synthetic-1");
    assertThat(parser.getPath()).as("库名段照常解析").isEqualTo("kg-abcdef01-it_x");
  }

  @Test
  void jdbcAuthUrl_propertyInfo_readsCredentialsFromUserinfo() throws SQLException {
    MysqlConnection connection = new MysqlConnection("mysql", "ut", 3306, "kg-abcdef01-it_x");
    SlotCredentials credentials = new SlotCredentials("ku_abcdef01", "pass-synthetic-1", null);
    String url = connection.deriveUrls(credentials).get("jdbcAuth");

    DriverPropertyInfo[] props = new Driver().getPropertyInfo(url, new Properties());

    assertThat(props).as("userinfo 形态 URL 可被驱动入口解析（返回完整属性集）").isNotEmpty();
    assertThat(propertyValue(props, "user"))
        .as("getPropertyInfo 从 URL userinfo 读出 user")
        .isEqualTo("ku_abcdef01");
    assertThat(propertyValue(props, "password"))
        .as("getPropertyInfo 从 URL userinfo 读出 password")
        .isEqualTo("pass-synthetic-1");
  }

  private static String propertyValue(DriverPropertyInfo[] props, String name) {
    for (DriverPropertyInfo prop : props) {
      if (name.equals(prop.name)) {
        return prop.value;
      }
    }
    return null;
  }
}
