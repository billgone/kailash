/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.test.KailashItApplication;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.orm.jpa.JpaSystemException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(
    classes = KailashItApplication.class,
    properties = {
      "wxcount.tenant.routing.enabled=false",
      "wxcount.event.broadcast.enabled=false",
      "wxcount.event.hub.enabled=false",
      "wxcount.i18n.additional-basenames=i18n/kailash-messages",
      "spring.ai.openai.base-url=http://localhost:4000",
      "spring.ai.openai.api-key=it-placeholder-key",

      "spring.datasource.url=jdbc:sqlite:target/kailash-ut/slot-idempotency-key.db",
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
    "V019 on real sqlite: idempotency key unique index + NULL coexistence + derived lookup")
class SlotIdempotencyKeySchemaTest {

  private static final Path DB_PATH = Path.of("target/kailash-ut/slot-idempotency-key.db");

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

  @Autowired SlotRepository slotRepository;
  @Autowired PlatformTransactionManager transactionManager;

  private TransactionTemplate tx() {
    return new TransactionTemplate(transactionManager);
  }

  private SlotEntity row(String slotId, String key, String owner) {
    SlotEntity e = new SlotEntity();
    e.setSlotId(slotId);
    e.setCategory("demo");
    e.setCallerApp("schema-it");
    e.setCallerRun("SlotIdempotencyKeySchemaTest");
    e.setResourceName("res-" + slotId);
    e.setStatus(SlotStatus.ALLOCATED);
    e.setOwner(owner);
    e.setCreatedAt(Instant.now());
    e.setExpiresAt(Instant.now().plusSeconds(600));
    e.setStateChangedAt(Instant.now());
    e.setIdempotencyKey(key);
    return e;
  }

  @Test
  @DisplayName("同 (owner, category, key) 第二行被拒；行删除后键可复用；多行 NULL 共存")
  void uniqueIndexLifecycle() {
    tx().executeWithoutResult(t -> slotRepository.save(row("slot-idem-1", "k1", "u1")));

    assertThatThrownBy(
            () ->
                tx().executeWithoutResult(t -> slotRepository.save(row("slot-idem-2", "k1", "u1"))))
        .isInstanceOf(JpaSystemException.class)
        .hasMessageContaining("ka_slot.owner, ka_slot.category, ka_slot.idempotency_key");

    tx().executeWithoutResult(t -> slotRepository.save(row("slot-idem-3", "k1", "u2")));

    tx().executeWithoutResult(t -> slotRepository.save(row("slot-idem-4", "K1", "u1")));

    tx().executeWithoutResult(t -> slotRepository.save(row("slot-idem-5", null, "u1")));
    tx().executeWithoutResult(t -> slotRepository.save(row("slot-idem-6", null, "u1")));

    tx().executeWithoutResult(t -> slotRepository.deleteById("slot-idem-1"));
    tx().executeWithoutResult(t -> slotRepository.save(row("slot-idem-7", "k1", "u1")));

    Optional<SlotEntity> hit =
        slotRepository.findByOwnerAndCategoryAndIdempotencyKey("u1", "demo", "k1");
    assertThat(hit).isPresent();
    assertThat(hit.get().getSlotId()).isEqualTo("slot-idem-7");
    assertThat(slotRepository.findByOwnerAndCategoryAndIdempotencyKey("u1", "demo", "nope"))
        .isEmpty();
  }
}
