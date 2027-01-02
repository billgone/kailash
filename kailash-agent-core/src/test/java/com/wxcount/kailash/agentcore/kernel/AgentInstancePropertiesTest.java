/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agentcore.kernel;

import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.agentcore.kernel.AgentInstanceProperties.Instance;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class AgentInstancePropertiesTest {

  @Test
  void poolAndPlacementPropertiesExposeMutableConfiguration() {
    AgentInstanceProperties properties = new AgentInstanceProperties();
    properties.getPool().getEmpty().setEnabled(true);
    properties.getPool().getInitialized().setEnabled(false);
    assertThat(properties.getPool().getEmpty().isEnabled()).isTrue();
    assertThat(properties.getPool().getInitialized().isEnabled()).isFalse();

    AgentInstanceProperties.Instance.PoolDeclaration pool =
        new AgentInstanceProperties.Instance.PoolDeclaration();
    pool.setCapacity(5);
    AgentInstanceProperties.Instance.WarmupGroup group =
        new AgentInstanceProperties.Instance.WarmupGroup();
    group.setSchemaSuffix("app");
    group.setCreateSchemaPrivilege(true);
    group.setCount(5);
    pool.setWarmup(List.of(group));
    assertThat(pool.getCapacity()).isEqualTo(5);
    assertThat(pool.getWarmup()).containsExactly(group);
    assertThat(group.getSchemaSuffix()).isEqualTo("app");
    assertThat(group.isCreateSchemaPrivilege()).isTrue();
    assertThat(group.getCount()).isEqualTo(5);

    Instance instance = instance();
    instance.setPool(pool);
    instance.setPoolEndpoint("jdbc:postgresql://pooler:6432/db");
    instance.setSite("site-a");
    instance.setWeight(2.5);
    assertThat(instance.getPool()).isSameAs(pool);
    assertThat(instance.getPoolEndpoint()).isEqualTo("jdbc:postgresql://pooler:6432/db");
    assertThat(instance.getSite()).isEqualTo("site-a");
    assertThat(instance.getWeight()).isEqualTo(2.5);

    properties.setControlPlaneUrl("http://control-plane:8080");
    properties.setUsername("agent-1");
    properties.setPassword("secret");
    assertThat(properties.getControlPlaneUrl()).isEqualTo("http://control-plane:8080");
    assertThat(properties.getUsername()).isEqualTo("agent-1");
    assertThat(properties.getPassword()).isEqualTo("secret");
  }

  @Test
  void validConfigurationPasses() {
    AgentInstanceProperties properties = valid();

    assertThatCode(properties::validate).doesNotThrowAnyException();
  }

  @Test
  void tokenOnlyCredentialFormPasses() {
    Instance instance = instance();
    instance.setAdminUsername(null);
    instance.setAdminPassword(null);
    instance.setAdminToken("tok");
    AgentInstanceProperties properties = valid();
    properties.setInstances(List.of(instance));

    assertThatCode(properties::validate).doesNotThrowAnyException();
  }

  @Test
  void connectionAndAccountFieldsRequired() {
    assertThat(validateMessage(valid(p -> p.setControlPlaneUrl(null))))
        .contains("agent.control-plane-url");
    assertThat(validateMessage(valid(p -> p.setUsername(null)))).contains("agent.username");
    assertThat(validateMessage(valid(p -> p.setPassword(null)))).contains("agent.password");
  }

  @Test
  void snapshotGroupRequired() {
    assertThat(validateMessage(valid(p -> p.getSnapshot().setDir(null))))
        .contains("agent.snapshot.dir must be configured");
    assertThat(validateMessage(valid(p -> p.getSnapshot().setMaxBytes(0))))
        .contains("agent.snapshot.max-bytes must be a positive number");
  }

  @Test
  void schedulingDurationsMustBePositive() {
    assertThat(validateMessage(valid(p -> p.setHeartbeatInterval(null))))
        .contains("agent.heartbeat-interval");
    assertThat(validateMessage(valid(p -> p.setHeartbeatInterval(Duration.ZERO))))
        .contains("agent.heartbeat-interval");
    assertThat(validateMessage(valid(p -> p.setControlPlaneTimeout(Duration.ofSeconds(-1)))))
        .contains("agent.control-plane-timeout");
  }

  @Test
  void reconnectAndPingPongParametersValidatedAndDefaulted() {
    AgentInstanceProperties fresh = new AgentInstanceProperties();
    assertThat(fresh.getReconnectMinBackoff()).isEqualTo(Duration.ofSeconds(1));
    assertThat(fresh.getReconnectMaxBackoff()).isEqualTo(Duration.ofSeconds(5));
    assertThat(fresh.getPingInterval()).isEqualTo(Duration.ofSeconds(10));
    assertThat(fresh.getPongTimeout()).isEqualTo(Duration.ofSeconds(30));

    assertThat(validateMessage(valid(p -> p.setReconnectMinBackoff(null))))
        .contains("agent.reconnect-min-backoff");
    assertThat(validateMessage(valid(p -> p.setReconnectMinBackoff(Duration.ZERO))))
        .contains("agent.reconnect-min-backoff");
    assertThat(validateMessage(valid(p -> p.setReconnectMaxBackoff(Duration.ofSeconds(-1)))))
        .contains("agent.reconnect-max-backoff");
    assertThat(validateMessage(valid(p -> p.setPingInterval(null))))
        .contains("agent.ping-interval");
    assertThat(validateMessage(valid(p -> p.setPongTimeout(Duration.ZERO))))
        .contains("agent.pong-timeout");
    assertThat(
            validateMessage(
                valid(
                    p -> {
                      p.setReconnectMinBackoff(Duration.ofSeconds(5));
                      p.setReconnectMaxBackoff(Duration.ofSeconds(1));
                    })))
        .contains("agent.reconnect-max-backoff must be >= agent.reconnect-min-backoff");
    assertThat(
            validateMessage(
                valid(
                    p -> {
                      p.setPingInterval(Duration.ofSeconds(30));
                      p.setPongTimeout(Duration.ofSeconds(10));
                    })))
        .contains("agent.pong-timeout must be >= agent.ping-interval");
  }

  @Test
  void registerTimeoutDefaultsToThirtySeconds() {
    assertThat(new AgentInstanceProperties().getRegisterTimeout())
        .isEqualTo(Duration.ofSeconds(30));
  }

  @Test
  void registerTimeoutMustBePositive() {
    assertThat(validateMessage(valid(p -> p.setRegisterTimeout(null))))
        .contains("agent.register-timeout");
    assertThat(validateMessage(valid(p -> p.setRegisterTimeout(Duration.ZERO))))
        .contains("agent.register-timeout");
    assertThat(validateMessage(valid(p -> p.setRegisterTimeout(Duration.ofSeconds(-1)))))
        .contains("agent.register-timeout");
  }

  @Test
  void validRegisterTimeoutPasses() {
    AgentInstanceProperties properties = valid(p -> p.setRegisterTimeout(Duration.ofNanos(1)));

    assertThatCode(properties::validate).doesNotThrowAnyException();
    assertThat(properties.getRegisterTimeout()).isEqualTo(Duration.ofNanos(1));
  }

  @Test
  void instancesMustNotBeEmpty() {
    assertThat(validateMessage(valid(p -> p.setInstances(List.of()))))
        .contains("agent.instances must declare at least one instance");
  }

  @Test
  void duplicateInstanceNameRejected() {
    assertThat(
            validateMessage(
                valid(
                    p -> {
                      Instance first = instance();
                      Instance second = instance();
                      second.setEndpoint("pg-1:5433");
                      p.setInstances(List.of(first, second));
                    })))
        .contains("agent.instances duplicate name: inst-1");
  }

  @Test
  void duplicateEndpointInSameCategoryRejected() {
    assertThat(
            validateMessage(
                valid(
                    p -> {
                      Instance first = instance();
                      Instance second = instance();
                      second.setName("pg-2");
                      p.setInstances(List.of(first, second));
                    })))
        .contains("agent.instances duplicate endpoint in category testcat");
  }

  @Test
  void sameEndpointAcrossCategoriesAllowed() {
    assertThatCode(
            () ->
                valid(
                    p -> {
                      Instance pg = instance();
                      Instance es = instance();
                      es.setName("es-1");
                      es.setCategory("elasticsearch");
                      p.setInstances(List.of(pg, es));
                    }))
        .doesNotThrowAnyException();
  }

  @Test
  void maxConcurrentOpsDefaultsAndMustBePositive() {
    AgentInstanceProperties fresh = new AgentInstanceProperties();
    assertThat(fresh.getMaxConcurrentOps()).as("缺省 16（agent.max-concurrent-ops）").isEqualTo(16);

    assertThat(validateMessage(valid(p -> p.setMaxConcurrentOps(0))))
        .contains("agent.max-concurrent-ops must be a positive integer");
    assertThat(validateMessage(valid(p -> p.setMaxConcurrentOps(-1))))
        .contains("agent.max-concurrent-ops must be a positive integer");
    assertThatCode(

            valid(p -> p.setMaxConcurrentOps(1))::validate)
        .doesNotThrowAnyException();
  }

  @Test
  void instanceIdentityFieldsRequired() {
    assertThat(instanceMessage(valid(), i -> i.setName(null))).contains("agent.instances[].name");
    assertThat(instanceMessage(valid(), i -> i.setCategory(null)))
        .contains("agent.instances[].category");
    assertThat(instanceMessage(valid(), i -> i.setEndpoint(null)))
        .contains("agent.instances[].endpoint");
  }

  @Test
  void instanceCapacityMustBePositive() {
    assertThat(instanceMessage(valid(), i -> i.setCapacity(null)))
        .contains("capacity must be a positive integer");
    assertThat(instanceMessage(valid(), i -> i.setCapacity(0)))
        .contains("capacity must be a positive integer");
  }

  @Test
  void halfUsernamePasswordPairRejected() {
    assertThat(instanceMessage(valid(), i -> i.setAdminPassword(null)))
        .contains("must be configured together");
    assertThat(instanceMessage(valid(), i -> i.setAdminUsername(null)))
        .contains("must be configured together");
  }

  @Test
  void tokenAndUsernamePasswordGroupMutuallyExclusive() {
    assertThat(
            instanceMessage(
                valid(),
                i -> {
                  i.setAdminUsername("admin");
                  i.setAdminPassword("pw");
                  i.setAdminToken("tok");
                }))
        .contains("mutually exclusive");
  }

  @Test
  void accessorsRoundTrip() {
    AgentInstanceProperties properties = valid();
    Instance instance = instance();
    properties.setInstances(List.of(instance));

    properties.setControlPlaneTimeout(Duration.ofSeconds(9));

    assertThat(properties.getControlPlaneTimeout()).isEqualTo(Duration.ofSeconds(9));
    assertThat(properties.getInstances()).hasSize(1);

    instance.setManagementUrl("http://mgmt:1");
    instance.setAdminToken("tok-x");
    instance.setVersion("9");
    instance.setAttributes(Map.of("k", "v"));
    assertThat(instance.getManagementUrl()).isEqualTo("http://mgmt:1");
    assertThat(instance.getAdminToken()).isEqualTo("tok-x");
    assertThat(instance.getVersion()).isEqualTo("9");
    assertThat(instance.getAttributes()).containsEntry("k", "v");
    assertThat(properties.getHeartbeatInterval()).isNotNull();
    assertThat(properties.getSnapshot().getMaxBytes()).isPositive();
    assertThat(properties.getSnapshot().getDir()).isEqualTo(Path.of("/data/agent-snapshots"));
  }

  private static AgentInstanceProperties valid() {
    AgentInstanceProperties properties = new AgentInstanceProperties();
    properties.setControlPlaneUrl("http://cp:18080");
    properties.setUsername("agent-1");
    properties.setPassword("pw");
    properties.setInstances(List.of(instance()));
    return properties;
  }

  private static AgentInstanceProperties valid(
      java.util.function.Consumer<AgentInstanceProperties> mutator) {
    AgentInstanceProperties properties = valid();
    mutator.accept(properties);
    return properties;
  }

  private static Instance instance() {
    Instance instance = new Instance();
    instance.setName("inst-1");
    instance.setCategory("testcat");
    instance.setEndpoint("inst-1:5432");
    instance.setCapacity(1);
    instance.setAdminUsername("admin");
    instance.setAdminPassword("pw");
    return instance;
  }

  private static String validateMessage(AgentInstanceProperties properties) {
    return thrownMessage(properties::validate);
  }

  private static String instanceMessage(
      AgentInstanceProperties properties, java.util.function.Consumer<Instance> mutator) {
    mutator.accept(properties.getInstances().get(0));
    return thrownMessage(properties::validate);
  }

  private static String thrownMessage(Runnable runnable) {
    return org.assertj.core.api.Assertions.catchThrowableOfType(
            InternalErrorException.class, runnable::run)
        .getMessage();
  }
}
