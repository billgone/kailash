/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.camellia;

import com.wxcount.kailash.redis.common.AclRuleComposer;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import static org.assertj.core.api.Assertions.assertThat;

class ProxyDisabledCommandsConfigTest {

  @Test
  @SuppressWarnings("unchecked")
  void disabledCommandsValueMatchesProductionMethod() throws IOException {
    Map<String, Object> root = loadTemplate();
    Map<String, Object> proxyConf = (Map<String, Object>) root.get("camellia-redis-proxy");
    Map<String, Object> config = (Map<String, Object>) proxyConf.get("config");

    Object value = config.get("disabled.commands");
    assertThat(value)
        .as("camellia-redis-proxy.config.disabled.commands 必须逐字等于生产禁命令单一源")
        .isEqualTo(AclRuleComposer.proxyDisabledCommands());
  }

  @Test
  @SuppressWarnings("unchecked")
  void commandDisablePluginIsWiredInPluginChain() throws IOException {

    Map<String, Object> root = loadTemplate();
    Map<String, Object> proxyConf = (Map<String, Object>) root.get("camellia-redis-proxy");
    Map<String, Object> config = (Map<String, Object>) proxyConf.get("config");

    Object pluginList = config.get("proxy.plugin.list");
    assertThat(pluginList).isNotNull();
    List<String> plugins = List.of(String.valueOf(pluginList).split(","));
    assertThat(plugins).contains("commandDisablePlugin");
  }

  private static Map<String, Object> loadTemplate() throws IOException {
    try (InputStream in =
        ProxyDisabledCommandsConfigTest.class.getResourceAsStream("/application.yml")) {
      assertThat(in).as("application.yml 须在 classpath 上（src/main/resources 模板）").isNotNull();
      return new Yaml().load(in);
    }
  }
}
