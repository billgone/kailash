/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import com.wxcount.kailash.test.KailashItApplication;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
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

      "spring.datasource.url=jdbc:sqlite:target/kailash-ut/category-enablement-repo.db",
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
@DisplayName(
    "CategoryEnablementRepository on real sqlite: saveOverride select-then-merge keeps one row")
class CategoryEnablementRepositoryTest {

  private static final Path DB_PATH = Path.of("target/kailash-ut/category-enablement-repo.db");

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

  @Autowired CategoryEnablementRepository repository;

  @Autowired PlatformTransactionManager transactionManager;

  TransactionTemplate transactionTemplate;

  @BeforeEach
  void setUpTransactionTemplate() {
    transactionTemplate = new TransactionTemplate(transactionManager);
  }

  @Test
  @DisplayName(
      "second saveOverride on same category merges existing row: count unchanged, value latest")
  void secondSaveOverrideMergesInsteadOfInserting() {
    long baseline = repository.count();

    transactionTemplate.executeWithoutResult(tx -> repository.saveOverride("ce-repo-a", true));
    assertThat(repository.findEnabled("ce-repo-a")).contains(true);
    assertThat(repository.findByCategory("ce-repo-a"))
        .as("first saveOverride inserts exactly one row with db-generated identity id")
        .hasValueSatisfying(
            row -> {
              assertThat(row.getId()).isNotNull();
              assertThat(row.isEnabled()).isTrue();
            });
    assertThat(repository.count())
        .as("first saveOverride adds exactly one row")
        .isEqualTo(baseline + 1);

    transactionTemplate.executeWithoutResult(tx -> repository.saveOverride("ce-repo-a", false));
    assertThat(repository.findEnabled("ce-repo-a"))
        .as("second saveOverride must update the value, not insert a second row")
        .contains(false);
    assertThat(repository.count())
        .as("second saveOverride on same category must NOT insert a new row")
        .isEqualTo(baseline + 1);
  }
}
