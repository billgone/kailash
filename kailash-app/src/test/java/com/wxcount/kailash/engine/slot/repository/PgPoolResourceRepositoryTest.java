/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import com.wxcount.kailash.engine.pool.model.PgPoolResourceState;
import com.wxcount.kailash.test.KailashItApplication;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(
    classes = KailashItApplication.class,
    properties = {
      "wxcount.tenant.routing.enabled=false",
      "wxcount.event.broadcast.enabled=false",
      "wxcount.event.hub.enabled=false",
      "wxcount.i18n.additional-basenames=i18n/kailash-messages",
      "spring.ai.openai.base-url=http://localhost:4000",
      "spring.ai.openai.api-key=it-placeholder-key",
      "spring.datasource.url=jdbc:sqlite:target/kailash-ut/pg-pool-discard-repo.db",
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
      "kailash.auth.root-password=it-root-pwd-012",
      "kailash.auth.scan-interval=1h",
      "spring.autoconfigure.exclude="
          + "org.springframework.boot.elasticsearch.autoconfigure.ElasticsearchRestClientAutoConfiguration,"
          + "org.springframework.boot.elasticsearch.autoconfigure.ElasticsearchClientAutoConfiguration,"
          + "org.springframework.boot.data.elasticsearch.autoconfigure.DataElasticsearchAutoConfiguration,"
          + "org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration,"
          + "org.springframework.boot.data.redis.autoconfigure.DataRedisReactiveAutoConfiguration"
    })
class PgPoolResourceRepositoryTest {

  private static final Path DB = Path.of("target/kailash-ut/pg-pool-discard-repo.db");

  static {
    try {
      Files.createDirectories(DB.getParent());
      Files.deleteIfExists(DB);
      Files.deleteIfExists(Path.of(DB + "-wal"));
      Files.deleteIfExists(Path.of(DB + "-shm"));
    } catch (java.io.IOException e) {
      throw new ExceptionInInitializerError(e);
    }
  }

  @Autowired private PgPoolResourceRepository resources;
  @Autowired private PlatformTransactionManager transactions;

  @BeforeEach
  void cleanRows() {
    new TransactionTemplate(transactions).executeWithoutResult(status -> resources.deleteAll());
  }

  @Test
  void confirmedDiscardTombstoneWaitsForRetryAndClaimClearsConfirmation() {
    Instant now = Instant.parse("2027-01-01T00:00:00Z");
    Instant retry = now.plusSeconds(30);
    PgPoolResourceEntity row = resource("discard-1", now, retry);
    row.setCleanupConfirmedAt(now);
    new TransactionTemplate(transactions).executeWithoutResult(status -> resources.save(row));

    assertThat(resources.findWorkerCandidates(List.of(PgPoolResourceState.DISCARDING), now, now))
        .isEmpty();
    Integer beforeRetry =
        new TransactionTemplate(transactions)
            .execute(
                status ->
                    resources.claimForWorker(
                        "discard-1", List.of(PgPoolResourceState.DISCARDING), now, now));
    assertThat(beforeRetry).isZero();

    assertThat(
            resources.findWorkerCandidates(List.of(PgPoolResourceState.DISCARDING), retry, retry))
        .hasSize(1);
    Integer atRetry =
        new TransactionTemplate(transactions)
            .execute(
                status ->
                    resources.claimForWorker(
                        "discard-1", List.of(PgPoolResourceState.DISCARDING), retry, retry));
    assertThat(atRetry).isEqualTo(1);
    PgPoolResourceEntity claimed = resources.findById("discard-1").orElseThrow();
    assertThat(claimed.getCleanupConfirmedAt()).isNull();
    assertThat(claimed.getCurrentAttempt()).isEqualTo(2);
  }

  @Test
  void waitProjectionExcludesConfirmedDiscardTombstone() {
    Instant now = Instant.parse("2027-01-01T00:00:00Z");
    PgPoolResourceEntity confirmed = resource("confirmed", now, now.plusSeconds(30));
    confirmed.setCleanupConfirmedAt(now);
    PgPoolResourceEntity pending = resource("pending", now, now.plusSeconds(30));
    new TransactionTemplate(transactions)
        .executeWithoutResult(
            status -> {
              resources.save(confirmed);
              resources.save(pending);
            });

    assertThat(resources.oldestWaitByInstanceAndState())
        .singleElement()
        .satisfies(
            projection -> {
              assertThat(projection.getInstanceName()).isEqualTo("pg-1");
              assertThat(projection.getState()).isEqualTo(PgPoolResourceState.DISCARDING);
            });
  }

  private static PgPoolResourceEntity resource(String id, Instant now, Instant retry) {
    PgPoolResourceEntity row = new PgPoolResourceEntity();
    row.setId(id);
    row.setInstanceName("pg-1");
    row.setSchemaSuffix("app");
    row.setCreateSchemaPrivilege(false);
    row.setState(PgPoolResourceState.DISCARDING);
    row.setGeneration(1);
    row.setCurrentAttempt(1);
    row.setAttemptStartedAt(now.minusSeconds(60));
    row.setNextRetryAt(retry);
    row.setUpdatedAt(now);
    row.setCreatedAt(now.minusSeconds(120));
    return row;
  }
}
