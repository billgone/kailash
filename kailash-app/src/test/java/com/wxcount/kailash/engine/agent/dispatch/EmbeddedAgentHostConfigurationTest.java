/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.dispatch;

import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.agentcore.contract.ProductVersion;
import com.wxcount.kailash.agentcore.kernel.AgentInstanceProperties;
import com.wxcount.kailash.agentcore.kernel.AgentSnapshotReconciler;
import com.wxcount.kailash.agentcore.kernel.AgentStripeExecutor;
import com.wxcount.kailash.agentcore.kernel.FileSystemSnapshotStore;
import com.wxcount.kailash.agentcore.kernel.LocalAgentInstanceCatalog;
import com.wxcount.kailash.engine.agent.facade.AgentRegistryFacade;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EmbeddedAgentHostConfigurationTest {

  @TempDir Path tempDir;

  private Path writeAgentYml() throws IOException {
    Path file = tempDir.resolve("agent-embedded.yml");
    Files.writeString(
        file,
        """
        agent:
          snapshot:
            dir: %s
            max-bytes: 1048576
          instances:
            - name: emb-mysql-1
              category: mysql
              endpoint: jdbc:stub://emb-mysql-1
              capacity: 7
              site: site-main
              weight: 2.5
              admin-username: ${EMBEDDED_ADMIN_USER:emb-admin}
              admin-password: secret
        """
            .formatted(tempDir.resolve("snapshots")));
    return file;
  }

  private static StandardEnvironment environmentWith(Map<String, Object> extra) {
    StandardEnvironment environment = new StandardEnvironment();
    environment.getPropertySources().addFirst(new MapPropertySource("test-extra", extra));
    return environment;
  }

  @Test
  @DisplayName("loadEmbeddedProperties binds every consumed segment and resolves env placeholders")
  void loadsAndBindsAllSegments() throws IOException {
    EmbeddedAgentProperties properties = new EmbeddedAgentProperties();
    properties.setEmbeddedConfig(writeAgentYml().toString());

    AgentInstanceProperties loaded =
        EmbeddedAgentHostConfiguration.loadEmbeddedProperties(
            environmentWith(Map.of("EMBEDDED_ADMIN_USER", "emb-admin")), properties);

    assertThat(loaded.getSnapshot().getDir()).isEqualTo(tempDir.resolve("snapshots"));
    assertThat(loaded.getSnapshot().getMaxBytes()).isEqualTo(1048576L);
    assertThat(loaded.getInstances()).hasSize(1);
    AgentInstanceProperties.Instance instance = loaded.getInstances().get(0);
    assertThat(instance.getName()).isEqualTo("emb-mysql-1");
    assertThat(instance.getCategory()).isEqualTo("mysql");
    assertThat(instance.getEndpoint()).isEqualTo("jdbc:stub://emb-mysql-1");
    assertThat(instance.getCapacity()).isEqualTo(7);
    assertThat(instance.getSite()).isEqualTo("site-main");
    assertThat(instance.getWeight()).isEqualTo(2.5);
    assertThat(instance.getAdminUsername()).isEqualTo("emb-admin");
    assertThat(instance.getAdminPassword()).isEqualTo("secret");
  }

  @Test
  @DisplayName("missing embedded-config path fails fast at load")
  void missingPathFailsFast() {
    EmbeddedAgentProperties properties = new EmbeddedAgentProperties();

    assertThatThrownBy(
            () ->
                EmbeddedAgentHostConfiguration.loadEmbeddedProperties(
                    new StandardEnvironment(), properties))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("kailash.agent.embedded-config");
  }

  @Test
  @DisplayName("nonexistent config file fails fast at load")
  void missingFileFailsFast() {
    EmbeddedAgentProperties properties = new EmbeddedAgentProperties();
    properties.setEmbeddedConfig(tempDir.resolve("nope.yml").toString());

    assertThatThrownBy(
            () ->
                EmbeddedAgentHostConfiguration.loadEmbeddedProperties(
                    new StandardEnvironment(), properties))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("not found");
  }

  @Test
  @DisplayName("empty instances declaration fails fast at load")
  void emptyInstancesFailsFast() throws IOException {
    Path file = tempDir.resolve("empty.yml");
    Files.writeString(file, "agent:\n  snapshot:\n    dir: /tmp/x\n");
    EmbeddedAgentProperties properties = new EmbeddedAgentProperties();
    properties.setEmbeddedConfig(file.toString());

    assertThatThrownBy(
            () ->
                EmbeddedAgentHostConfiguration.loadEmbeddedProperties(
                    new StandardEnvironment(), properties))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("at least one");
  }

  @Test
  @DisplayName("partial admin credentials fail fast at load")
  void partialAdminCredentialsFailFastAtLoad() throws IOException {
    Path file = tempDir.resolve("partial-admin.yml");
    Files.writeString(
        file,
        """
        agent:
          snapshot:
            dir: %s
            max-bytes: 1048576
          instances:
            - name: emb-mysql-1
              category: mysql
              endpoint: jdbc:stub://emb-mysql-1
              capacity: 7
              admin-password: only-password
        """
            .formatted(tempDir.resolve("snapshots")));
    EmbeddedAgentProperties properties = new EmbeddedAgentProperties();
    properties.setEmbeddedConfig(file.toString());

    assertThatThrownBy(
            () ->
                EmbeddedAgentHostConfiguration.loadEmbeddedProperties(
                    new StandardEnvironment(), properties))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("admin-username and admin-password must be configured together");
  }

  @Test
  @DisplayName("admin token alongside username/password fails fast at load")
  void adminTokenConflictFailsFastAtLoad() throws IOException {
    Path file = tempDir.resolve("token-conflict.yml");
    Files.writeString(
        file,
        """
        agent:
          snapshot:
            dir: %s
            max-bytes: 1048576
          instances:
            - name: emb-mysql-1
              category: mysql
              endpoint: jdbc:stub://emb-mysql-1
              capacity: 7
              admin-username: emb-admin
              admin-password: secret
              admin-token: also-token
        """
            .formatted(tempDir.resolve("snapshots")));
    EmbeddedAgentProperties properties = new EmbeddedAgentProperties();
    properties.setEmbeddedConfig(file.toString());

    assertThatThrownBy(
            () ->
                EmbeddedAgentHostConfiguration.loadEmbeddedProperties(
                    new StandardEnvironment(), properties))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("mutually exclusive");
  }

  @Test
  @DisplayName("zero heartbeat-interval fails fast at load, registration never invoked")
  void zeroHeartbeatIntervalFailsFastBeforeRegistration() throws IOException {
    Path file = tempDir.resolve("heartbeat-zero.yml");
    Files.writeString(
        file,
        """
        agent:
          heartbeat-interval: 0s
          snapshot:
            dir: %s
            max-bytes: 1048576
          instances:
            - name: emb-mysql-1
              category: mysql
              endpoint: jdbc:stub://emb-mysql-1
              capacity: 7
              admin-username: emb-admin
              admin-password: secret
        """
            .formatted(tempDir.resolve("snapshots")));
    AgentRegistryFacade facade = Mockito.mock(AgentRegistryFacade.class);

    new ApplicationContextRunner()
        .withBean(AgentRegistryFacade.class, () -> facade)
        .withBean(ProductVersion.class, () -> new ProductVersion(0, 11, 7))
        .withUserConfiguration(
            EmbeddedPropertiesConfiguration.class, EmbeddedAgentHostConfiguration.class)
        .withPropertyValues("kailash.agent.embedded=true", "kailash.agent.embedded-config=" + file)
        .run(
            context -> {
              assertThat(context).hasFailed();
              assertThat(context.getStartupFailure())
                  .hasRootCauseInstanceOf(InternalErrorException.class)
                  .hasMessageContaining("heartbeat-interval");
            });

    Mockito.verify(facade, Mockito.never()).registerEmbedded(Mockito.any());
  }

  @Test
  @DisplayName("ready event drives registration exactly once on valid config")
  void readyEventRegistersEmbeddedExactlyOnceOnValidConfig() throws IOException {
    String configPath = writeAgentYml().toString();
    AgentRegistryFacade facade = Mockito.mock(AgentRegistryFacade.class);

    new ApplicationContextRunner()
        .withBean(AgentRegistryFacade.class, () -> facade)
        .withBean(ProductVersion.class, () -> new ProductVersion(0, 11, 7))
        .withUserConfiguration(
            EmbeddedPropertiesConfiguration.class, EmbeddedAgentHostConfiguration.class)
        .withPropertyValues(
            "kailash.agent.embedded=true", "kailash.agent.embedded-config=" + configPath)
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              context
                  .getSourceApplicationContext()
                  .publishEvent(
                      new ApplicationReadyEvent(
                          new SpringApplication(),
                          null,
                          context.getSourceApplicationContext(),
                          null));
            });

    Mockito.verify(facade, Mockito.times(1)).registerEmbedded(Mockito.any());
  }

  @Test
  @DisplayName("embedded host assembly passes the injected PG pool size without a driver default")
  void embeddedHostAssemblyUsesInjectedPgPoolSize() {
    EmbeddedAgentHost host =
        new EmbeddedAgentHostConfiguration()
            .embeddedAgentHost(null, null, null, null, null, null, 13, 6);

    assertThat(ReflectionTestUtils.getField(host, "pgPoolSize")).isEqualTo(13);
    assertThat(ReflectionTestUtils.getField(host, "pgWorkerPoolSize")).isEqualTo(6);
  }

  @Test
  @DisplayName("components assemble only when kailash.agent.embedded=true")
  void conditionalAssemblyGatesOnProperty() throws IOException {
    String configPath = writeAgentYml().toString();
    ApplicationContextRunner runner =
        new ApplicationContextRunner()
            .withUserConfiguration(
                HostStubConfiguration.class, EmbeddedAgentHostConfiguration.class)
            .withPropertyValues("kailash.agent.embedded-config=" + configPath);

    runner.run(
        context -> {
          assertThat(context).doesNotHaveBean(InstanceCatalog.class);
          assertThat(context).doesNotHaveBean(SnapshotStore.class);
          assertThat(context).doesNotHaveBean(EmbeddedAgentHost.class);
        });

    runner
        .withPropertyValues("kailash.agent.embedded=true")
        .run(
            context -> {
              assertThat(context).hasSingleBean(LocalAgentInstanceCatalog.class);
              assertThat(context).hasSingleBean(SnapshotStore.class);
              assertThat(context).hasSingleBean(AgentSnapshotReconciler.class);
              assertThat(context).hasSingleBean(EmbeddedAgentHost.class);

              assertThat(context).doesNotHaveBean(AgentInstanceProperties.class);
            });

    assertThat(EmbeddedAgentHostConfiguration.class.getAnnotation(ConditionalOnProperty.class))
        .isNotNull()
        .satisfies(conditional -> assertThat(conditional.name()).containsExactly("embedded"));
  }

  @Test
  @DisplayName("stripes.onIdle wiring re-runs busy-skipped snapshot refs after lock drain")
  void idleDrainReconcilesSkippedSnapshotRefsPush() throws Exception {
    String configPath = writeAgentYml().toString();
    new ApplicationContextRunner()
        .withUserConfiguration(HostStubConfiguration.class, EmbeddedAgentHostConfiguration.class)
        .withPropertyValues(
            "kailash.agent.embedded=true", "kailash.agent.embedded-config=" + configPath)
        .run(
            context -> {
              AgentSnapshotReconciler reconciler = context.getBean(AgentSnapshotReconciler.class);
              AgentStripeExecutor stripes = context.getBean(AgentStripeExecutor.class);
              Path dir = context.getBean(FileSystemSnapshotStore.class).dir();
              Files.createDirectories(dir);
              Path keep = dir.resolve("keep-ref.snap");
              Path orphan = dir.resolve("orphan-ref.snap");
              Files.writeString(keep, "keep");
              Files.writeString(orphan, "orphan");

              FileTime stale = FileTime.from(Instant.now().minusSeconds(120));
              Files.setLastModifiedTime(keep, stale);
              Files.setLastModifiedTime(orphan, stale);

              AgentSnapshotReconciler.ReconcileResult skipped =
                  reconciler.reconcilePushed(Set.of("keep-ref"), () -> true);
              assertThat(skipped.skipped()).as("忙门命中回 skipped=true").isTrue();
              assertThat(orphan).as("忙门命中本轮不删孤儿").exists();

              CountDownLatch done = new CountDownLatch(1);
              stripes.execute(
                  "slot-idle",
                  () -> {
                    done.countDown();
                    return null;
                  });
              assertThat(done.await(5, TimeUnit.SECONDS)).as("瞬时任务完成").isTrue();
              awaitDeleted(orphan);

              assertThat(orphan).as("归零重跑清掉孤儿文件").doesNotExist();
              assertThat(keep).as("清单内文件保留").exists();
            });
  }

  private static void awaitDeleted(Path file) throws InterruptedException {
    for (int i = 0; i < 40 && Files.exists(file); i++) {
      TimeUnit.MILLISECONDS.sleep(50);
    }
  }

  @EnableConfigurationProperties(EmbeddedAgentProperties.class)
  static class HostStubConfiguration {

    @org.springframework.context.annotation.Bean
    ProductVersion engineVersion() {
      return new ProductVersion(0, 11, 7);
    }

    @org.springframework.context.annotation.Bean
    AgentRegistryFacade agentRegistryFacade() {
      return Mockito.mock(AgentRegistryFacade.class);
    }
  }

  @EnableConfigurationProperties(EmbeddedAgentProperties.class)
  static class EmbeddedPropertiesConfiguration {}
}
