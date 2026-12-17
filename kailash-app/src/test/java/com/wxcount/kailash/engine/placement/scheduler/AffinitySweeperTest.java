/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.placement.scheduler;

import com.wxcount.kailash.engine.placement.PlacementProperties;
import com.wxcount.kailash.engine.placement.facade.PlacementFacade;
import com.wxcount.kailash.engine.placement.repository.AffinityEntity;
import com.wxcount.kailash.engine.placement.repository.AffinityRepository;
import com.wxcount.kailash.test.KailashItApplication;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

@SpringBootTest(
    classes = KailashItApplication.class,
    properties = {
      "wxcount.tenant.routing.enabled=false",
      "wxcount.event.broadcast.enabled=false",
      "wxcount.event.hub.enabled=false",
      "wxcount.i18n.additional-basenames=i18n/kailash-messages",
      "spring.ai.openai.base-url=http://localhost:4000",
      "spring.ai.openai.api-key=it-placeholder-key",
      "wxcount.framework.llm.enabled=false",

      "spring.datasource.url=jdbc:sqlite:target/kailash-ut/affinity-sweeper.db",
      "spring.datasource.driver-class-name=org.sqlite.JDBC",
      "spring.datasource.hikari.maximum-pool-size=1",
      "spring.datasource.hikari.data-source-properties.journal_mode=WAL",
      "spring.datasource.hikari.data-source-properties.busy_timeout=5000",
      "spring.flyway.locations=classpath:db/migration/sqlite",
      "spring.jpa.hibernate.ddl-auto=validate",
      "spring.jpa.open-in-view=false",
      "spring.jpa.properties.hibernate.dialect=org.hibernate.community.dialect.SQLiteDialect",

      "kailash.slot.scan-interval=1h",
      "kailash.slot.transition-reconcile=1h",
      "kailash.auth.scan-interval=1h",
      "kailash.placement.affinity-scan-interval=1h",

      "kailash.auth.root-password=it-root-pwd-012",
      "spring.autoconfigure.exclude="
          + "org.springframework.boot.elasticsearch.autoconfigure.ElasticsearchRestClientAutoConfiguration,"
          + "org.springframework.boot.elasticsearch.autoconfigure.ElasticsearchClientAutoConfiguration,"
          + "org.springframework.boot.data.elasticsearch.autoconfigure.DataElasticsearchAutoConfiguration,"
          + "org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration,"
          + "org.springframework.boot.data.redis.autoconfigure.DataRedisReactiveAutoConfiguration"
    })
@DisplayName("affinity TTL sweeper: deletes expired, keeps unexpired, ignores released slots")
class AffinitySweeperTest {

  private static final Path DB_PATH = Path.of("target/kailash-ut/affinity-sweeper.db");

  static {

    try {
      Files.createDirectories(DB_PATH.getParent());
      Files.deleteIfExists(DB_PATH);
      Files.deleteIfExists(Path.of(DB_PATH + "-wal"));
      Files.deleteIfExists(Path.of(DB_PATH + "-shm"));
    } catch (IOException e) {
      throw new IllegalStateException("failed to reset ut sqlite db: " + DB_PATH, e);
    }
  }

  private static final String TENANT = "tenant-a";
  private static final String CATEGORY = "mysql";

  @Autowired private AffinitySweeper sweeper;
  @Autowired private AffinityRepository affinityRepository;

  @Test
  @DisplayName(
      "TTL-expired deletion: records with updated_at older than 24h are removed; unexpired records"
          + " stay untouched (affinity cleanup row of the §10 UT)")
  void sweepDeletesExpiredKeepsUnexpired() {
    AffinityEntity expired = insert("client-expired", Instant.now().minus(Duration.ofHours(25)));
    AffinityEntity fresh = insert("client-fresh", Instant.now().minus(Duration.ofHours(1)));

    sweeper.sweepOnce();

    assertThat(
            affinityRepository.findByTenantIdAndClientIdAndCategory(
                TENANT, "client-expired", CATEGORY))
        .as("a record beyond the TTL (25h > 24h) should be deleted in this round")
        .isEmpty();
    assertThat(
            affinityRepository.findByTenantIdAndClientIdAndCategory(
                TENANT, "client-fresh", CATEGORY))
        .as("a record within the TTL (1h < 24h) should be kept as-is")
        .hasValueSatisfying(
            e -> assertThat(e.getInstanceName()).isEqualTo(fresh.getInstanceName()));
  }

  @Test
  @DisplayName(
      "kept after release: a record whose slots are all released (no slot rows) but whose TTL has"
          + " not passed is still kept by the cleanup -- TTL is the only deletion criterion")
  void sweepKeepsFreshRecordOfReleasedSlot() {
    insert("client-released", Instant.now().minus(Duration.ofMinutes(5)));

    sweeper.sweepOnce();

    assertThat(
            affinityRepository.findByTenantIdAndClientIdAndCategory(
                TENANT, "client-released", CATEGORY))
        .as(
            "release does not delete affinity records (§6), and the sweeper must not clear them ahead of the TTL either")
        .isPresent();
  }

  @Test
  @DisplayName(
      "systematic failure of one facade round: the whole round catches the error, logs it, and"
          + " does not propagate to the scheduler (sweeper-pattern discipline)")
  void sweepOnceSwallowsFacadeFailure() {
    PlacementFacade failingFacade = mock(PlacementFacade.class);
    doThrow(new IllegalStateException("meta db unreachable"))
        .when(failingFacade)
        .sweepExpiredAffinity(any());
    AffinitySweeper isolated = new AffinitySweeper(failingFacade, new PlacementProperties());

    assertThatNoException()
        .as("the exception is contained by sweepOnce and does not escape to the Spring scheduler")
        .isThrownBy(isolated::sweepOnce);
  }

  @Test
  @DisplayName(
      "configureTasks: registers a fixed-delay task per kailash.placement.affinity-scan-interval")
  void configureTasksRegistersFixedDelayTask() {
    PlacementProperties properties = new PlacementProperties();
    properties.setAffinityScanInterval(Duration.ofSeconds(30));
    AffinitySweeper isolated = new AffinitySweeper(mock(PlacementFacade.class), properties);

    ScheduledTaskRegistrar registrar = new ScheduledTaskRegistrar();
    isolated.configureTasks(registrar);

    assertThat(registrar.hasTasks()).as("the scheduled task should have been registered").isTrue();
  }

  private AffinityEntity insert(String clientId, Instant updatedAt) {
    AffinityEntity entity = new AffinityEntity();
    entity.setTenantId(TENANT);
    entity.setClientId(clientId);
    entity.setCategory(CATEGORY);
    entity.setAgentId("agent-a");
    entity.setInstanceName("inst-a");
    entity.setSite("site-main");
    entity.setUpdatedAt(updatedAt);
    return affinityRepository.save(entity);
  }
}
