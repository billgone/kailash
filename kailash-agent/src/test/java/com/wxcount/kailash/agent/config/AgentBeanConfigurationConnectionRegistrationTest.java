/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agent.config;

import com.wxcount.kailash.agentcore.kernel.AgentSpecModules;
import com.wxcount.kailash.plugin.pg.PgConnection;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.spi.SpecModule;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

class AgentBeanConfigurationConnectionRegistrationTest {

  @Test
  void acquireResultJsonRestoresConcreteConnectionSubtype() {

    AgentSpecModules modules = new AgentSpecModules();
    assertThat(modules.data()).as("agent test classpath 应经 ServiceLoader 发现真实插件报到单").isNotEmpty();
    assertThat(modules.data().stream().map(SpecModule::connectionType))
        .as("每个真实报到单的 connectionType 都非 null（SpecModule 契约）")
        .doesNotContainNull();

    AgentBeanConfiguration configuration = new AgentBeanConfiguration();
    JsonMapper.Builder builder = JsonMapper.builder();
    configuration.agentSpecSubtypeRegistrar(modules).customize(builder);
    JsonMapper mapper = builder.build();

    String json =
        """
        {"credentials":{"username":"ku_1","password":"pw","token":null},
         "resourceName":"kg_a1b2c3d4_demo",
         "connection":{"category":"postgresql","scheme":"postgresql","host":"127.0.0.1",
           "port":15432,"database":"kailash","searchPath":"kg_a1b2c3d4_demo,public",
           "parameters":{}}}\
        """;
    AcquireResult back = mapper.readValue(json, AcquireResult.class);

    assertThat(back.connection()).isInstanceOf(PgConnection.class);
    PgConnection connection = (PgConnection) back.connection();
    assertThat(connection.category()).isEqualTo("postgresql");
    assertThat(connection.scheme()).isEqualTo("postgresql");
    assertThat(connection.host()).isEqualTo("127.0.0.1");
    assertThat(connection.port()).isEqualTo(15432);
    assertThat(connection.database()).isEqualTo("kailash");
    assertThat(connection.searchPath()).isEqualTo("kg_a1b2c3d4_demo,public");
  }
}
