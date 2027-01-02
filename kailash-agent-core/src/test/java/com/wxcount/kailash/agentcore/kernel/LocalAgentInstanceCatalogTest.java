/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agentcore.kernel;

import com.wxcount.kailash.agentcore.kernel.AgentInstanceProperties.Instance;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LocalAgentInstanceCatalogTest {

  @Test
  @DisplayName("agent.public-base-url fills instance attributes by default (putIfAbsent)")
  void agentPublicBaseUrlFillsInstanceAttributeByDefault() {
    AgentInstanceProperties properties = properties("http://agent-b:18081");
    properties.setInstances(List.of(instance("chrome-1", "chrome", null)));

    LocalAgentInstanceCatalog catalog = new LocalAgentInstanceCatalog(properties);

    InstanceHandle handle = catalog.require("chrome", "chrome-1");
    assertThat(handle.attributes())
        .containsEntry(InstanceHandle.PUBLIC_BASE_URL_ATTRIBUTE, "http://agent-b:18081");
  }

  @Test
  @DisplayName("instance-explicit public_base_url attribute wins over agent default")
  void instanceAttributeOverridesAgentDefault() {
    AgentInstanceProperties properties = properties("http://agent-b:18081");
    Instance instance = instance("chrome-1", "chrome", null);
    instance.setAttributes(
        Map.of(InstanceHandle.PUBLIC_BASE_URL_ATTRIBUTE, "http://agent-c:18081"));
    properties.setInstances(List.of(instance));

    LocalAgentInstanceCatalog catalog = new LocalAgentInstanceCatalog(properties);

    InstanceHandle handle = catalog.require("chrome", "chrome-1");
    assertThat(handle.attributes())
        .containsEntry(InstanceHandle.PUBLIC_BASE_URL_ATTRIBUTE, "http://agent-c:18081");
  }

  @Test
  @DisplayName("no attribute injected when agent public-base-url is unset")
  void unsetAgentPublicBaseUrlInjectsNothing() {
    AgentInstanceProperties properties = properties(null);
    properties.setInstances(List.of(instance("pg-1", "postgresql", null)));

    LocalAgentInstanceCatalog catalog = new LocalAgentInstanceCatalog(properties);

    InstanceHandle handle = catalog.require("postgresql", "pg-1");
    assertThat(handle.attributes()).doesNotContainKey(InstanceHandle.PUBLIC_BASE_URL_ATTRIBUTE);
  }

  @Test
  @DisplayName("adminToken instance assembles a token-credential handle")
  void adminTokenInstanceAssemblesTokenCredentials() {
    AgentInstanceProperties properties = properties(null);
    Instance tokenInstance = instance("hatchet-1", "hatchet", null);
    tokenInstance.setAdminToken("tok-1");
    properties.setInstances(List.of(tokenInstance));

    LocalAgentInstanceCatalog catalog = new LocalAgentInstanceCatalog(properties);

    InstanceHandle handle = catalog.require("hatchet", "hatchet-1");
    assertThat(handle.adminCredentials()).isNotNull();
    assertThat(handle.adminCredentials().token()).isEqualTo("tok-1");
  }

  @Test
  @DisplayName("credential-free instance assembles a null-credential handle")
  void credentialFreeInstanceAssemblesNullCredentials() {
    AgentInstanceProperties properties = properties(null);
    properties.setInstances(List.of(instance("redis-1", "redis", null)));

    LocalAgentInstanceCatalog catalog = new LocalAgentInstanceCatalog(properties);

    assertThat(catalog.require("redis", "redis-1").adminCredentials()).isNull();

    assertThat(catalog.find("redis", "no-such")).isEmpty();
    assertThat(catalog.size()).isEqualTo(1);
  }

  @Test
  @DisplayName("require rejects an undeclared instance with BadRequest")
  void undeclaredInstanceRejected() {
    AgentInstanceProperties properties = properties(null);
    properties.setInstances(List.of(instance("pg-1", "postgresql", null)));

    LocalAgentInstanceCatalog catalog = new LocalAgentInstanceCatalog(properties);

    org.assertj.core.api.Assertions.assertThatThrownBy(() -> catalog.require("redis", "elsewhere"))
        .isInstanceOf(com.wxcount.common.exception.BadRequestException.class)
        .hasMessageContaining("redis/elsewhere")
        .hasMessageContaining("not declared");
  }

  @Test
  void listAndPoolDeclarationAttributesReflectConfiguredInstances() {
    AgentInstanceProperties properties = properties(null);
    Instance instance = instance("pg-1", "postgresql", "18");
    instance.setPoolEndpoint("jdbc:postgresql://pooler:6432/db");
    var pool = new AgentInstanceProperties.Instance.PoolDeclaration();
    pool.setCapacity(2);
    var group = new AgentInstanceProperties.Instance.WarmupGroup();
    group.setSchemaSuffix("app");
    group.setCount(2);
    pool.setWarmup(List.of(group));
    instance.setPool(pool);
    properties.setInstances(List.of(instance));
    LocalAgentInstanceCatalog catalog = new LocalAgentInstanceCatalog(properties);

    assertThat(catalog.list("postgresql")).extracting(InstanceHandle::name).containsExactly("pg-1");
    assertThat(catalog.list("missing")).isEmpty();
    InstanceHandle handle = catalog.require("postgresql", "pg-1");
    assertThat(handle.attributes())
        .containsEntry(InstanceHandle.POOL_ENDPOINT_ATTRIBUTE, "jdbc:postgresql://pooler:6432/db")
        .containsKeys(InstanceHandle.POOL_ATTRIBUTE);
    assertThat((String) handle.attributes().get(InstanceHandle.POOL_ATTRIBUTE))
        .contains("app", "count", "2");
  }

  private static AgentInstanceProperties properties(String publicBaseUrl) {
    AgentInstanceProperties properties = new AgentInstanceProperties();
    properties.setPublicBaseUrl(publicBaseUrl);
    return properties;
  }

  private static Instance instance(String name, String category, String version) {
    Instance instance = new Instance();
    instance.setName(name);
    instance.setCategory(category);
    instance.setVersion(version);
    instance.setEndpoint(name + ":9222");
    instance.setCapacity(1);
    return instance;
  }
}
