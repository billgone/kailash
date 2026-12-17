/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import com.wxcount.kailash.engine.slot.service.SlotStatsSampleQuery;
import com.wxcount.kailash.engine.slot.service.SlotStatsService;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.dto.SlotStatsHourly;
import com.wxcount.kailash.sdk.dto.SlotStatsSample;
import com.wxcount.kailash.test.KailashItApplication;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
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

      "spring.datasource.url=jdbc:sqlite:target/kailash-ut/slot-stats-query-repo.db",
      "spring.datasource.driver-class-name=org.sqlite.JDBC",
      "spring.datasource.hikari.maximum-pool-size=1",
      "spring.datasource.hikari.data-source-properties.journal_mode=WAL",
      "spring.datasource.hikari.data-source-properties.busy_timeout=5000",
      "spring.flyway.locations=classpath:db/migration/sqlite",
      "spring.jpa.hibernate.ddl-auto=validate",
      "spring.jpa.open-in-view=false",
      "spring.jpa.properties.hibernate.dialect=org.hibernate.community.dialect.SQLiteDialect",

      "kailash.slot-stats.enabled=false",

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
    "SlotStats query face on real sqlite: owner isolation, filters, closed interval, id tiebreaker")
class SlotStatsQueryRepositoryTest {

  private static final Path DB_PATH = Path.of("target/kailash-ut/slot-stats-query-repo.db");

  private static final Instant T0 = Instant.now().truncatedTo(ChronoUnit.MICROS);

  private static final Instant BASE = T0.minusSeconds(2 * 3600);

  private static final AuthContext.CurrentUser ALICE =
      new AuthContext.CurrentUser("user-alice-id", "alice", UserRole.USER, null);

  private static final AuthContext.CurrentUser BOB =
      new AuthContext.CurrentUser("user-bob-id", "bob", UserRole.USER, null);

  private static final AuthContext.CurrentUser ROOT =
      new AuthContext.CurrentUser("root-id", "root", UserRole.ROOT, null);

  @Autowired SlotStatsService slotStatsService;

  @Autowired SlotStatsSampleRepository sampleRepository;

  @Autowired SlotStatsHourlyRepository hourlyRepository;

  @Autowired SlotStatsRollupStateRepository rollupStateRepository;

  @Autowired PlatformTransactionManager transactionManager;

  TransactionTemplate transactionTemplate;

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

  @BeforeEach
  void setUp() {
    transactionTemplate = new TransactionTemplate(transactionManager);
    transactionTemplate.executeWithoutResult(
        tx -> {
          sampleRepository.deleteAll();
          hourlyRepository.deleteAll();
          rollupStateRepository.deleteAll();

          SlotStatsRollupStateEntity idle = new SlotStatsRollupStateEntity();
          idle.setId(1L);
          idle.setLastAttemptedHour(T0.plusSeconds(3600));
          rollupStateRepository.save(idle);
        });
  }

  @AfterEach
  void clearAuthContext() {
    AuthContext.clear();
  }

  private SlotStatsSampleEntity sample(
      String slotId,
      String owner,
      String category,
      Instant sampledAt,
      Long docCount,
      String sizeBytes,
      String extraJson) {
    SlotStatsSampleEntity row = new SlotStatsSampleEntity();
    row.setSlotId(slotId);
    row.setOwner(owner);
    row.setTenantId("tenant-1");
    row.setAgentId("agent-1");
    row.setCategory(category);
    row.setSampledAt(sampledAt);
    row.setDocCount(docCount);
    row.setSizeBytes(sizeBytes);
    row.setExtraJson(extraJson);
    return row;
  }

  private void seedOwnerMatrix() {
    transactionTemplate.executeWithoutResult(
        tx -> {
          sampleRepository.save(
              sample("kg-it-pg-1", ALICE.userId(), "postgresql", BASE, 10L, "1024", null));
          sampleRepository.save(
              sample(
                  "kg-it-redis-1", ALICE.userId(), "redis", BASE.plusSeconds(60), 5L, "512", null));
          sampleRepository.save(
              sample(
                  "slot-bob-1", BOB.userId(), "postgresql", BASE.plusSeconds(120), 7L, null, null));
        });
  }

  private SlotStatsSampleQuery query(
      String slotId, List<String> categories, Instant from, Instant to) {
    return fullQuery(slotId, categories, from, to, 0, 20, "sampledAt", false, null);
  }

  private SlotStatsSampleQuery fullQuery(
      String slotId,
      List<String> categories,
      Instant from,
      Instant to,
      int page,
      int size,
      String sortField,
      boolean sortAsc,
      String owner) {
    return new SlotStatsSampleQuery(
        slotId, categories, from, to, page, size, sortField, sortAsc, owner);
  }

  @Test
  @DisplayName(
      "samples: USER pinned to own rows, owner param invalidated; ownerless rows invisible")
  void userPinnedToOwnRowsIgnoringOwnerParam() {

    seedOwnerMatrix();
    transactionTemplate.executeWithoutResult(
        tx -> sampleRepository.save(sample("kg-it-legacy-1", null, "redis", BASE, 1L, null, null)));

    AuthContext.set(ALICE);
    Page<SlotStatsSample> page =
        slotStatsService.pageSamples(
            fullQuery(null, List.of(), null, null, 0, 20, "sampledAt", false, BOB.userId()), ALICE);

    assertThat(page.getTotalElements()).isEqualTo(2);
    assertThat(page.getContent())
        .allMatch(row -> ALICE.userId().equals(row.owner()))
        .extracting(SlotStatsSample::slotId)
        .containsExactlyInAnyOrder("kg-it-pg-1", "kg-it-redis-1");
  }

  @Test
  @DisplayName("samples: ROOT sees all (incl. ownerless); owner filter narrows to that user")
  void rootSeesAllAndOwnerFilterWorks() {
    seedOwnerMatrix();
    transactionTemplate.executeWithoutResult(
        tx -> sampleRepository.save(sample("kg-it-legacy-1", null, "redis", BASE, 1L, null, null)));

    AuthContext.set(ROOT);
    Page<SlotStatsSample> all =
        slotStatsService.pageSamples(query(null, List.of(), null, null), ROOT);
    assertThat(all.getTotalElements()).isEqualTo(4);

    Page<SlotStatsSample> onlyBob =
        slotStatsService.pageSamples(
            fullQuery(null, List.of(), null, null, 0, 20, "sampledAt", false, BOB.userId()), ROOT);
    assertThat(onlyBob.getTotalElements()).isEqualTo(1);
    assertThat(onlyBob.getContent().get(0).slotId()).isEqualTo("slot-bob-1");
  }

  @Test
  @DisplayName("samples: slotId exact filter; other user's slotId yields an empty page (anti-enum)")
  void slotIdExactFilterAndOtherUserSlotIsEmptyPage() {
    seedOwnerMatrix();

    AuthContext.set(ALICE);
    Page<SlotStatsSample> own =
        slotStatsService.pageSamples(query("kg-it-pg-1", List.of(), null, null), ALICE);
    assertThat(own.getTotalElements()).isEqualTo(1);
    assertThat(own.getContent().get(0).slotId()).isEqualTo("kg-it-pg-1");

    Page<SlotStatsSample> foreign =
        slotStatsService.pageSamples(query("slot-bob-1", List.of(), null, null), ALICE);
    assertThat(foreign.getTotalElements()).isZero();
    assertThat(foreign.getContent()).isEmpty();
  }

  @Test
  @DisplayName(
      "samples: category IN filter (any-of), from/to closed interval (both bounds included)")
  void categoryInAndClosedIntervalFilters() {

    transactionTemplate.executeWithoutResult(
        tx -> {
          sampleRepository.save(
              sample(
                  "s-pg", ALICE.userId(), "postgresql", BASE.minusSeconds(1800), 1L, null, null));
          sampleRepository.save(
              sample("s-redis", ALICE.userId(), "redis", BASE.minusSeconds(1200), 2L, null, null));
          sampleRepository.save(
              sample("s-minio", ALICE.userId(), "minio", BASE.minusSeconds(600), 3L, null, null));
        });
    AuthContext.set(ALICE);

    Page<SlotStatsSample> twoCats =
        slotStatsService.pageSamples(
            query(null, List.of("postgresql", "redis"), null, null), ALICE);
    assertThat(twoCats.getTotalElements()).isEqualTo(2);

    Page<SlotStatsSample> window =
        slotStatsService.pageSamples(
            query(null, List.of(), BASE.minusSeconds(1200), BASE.minusSeconds(600)), ALICE);
    assertThat(window.getTotalElements()).isEqualTo(2);
    assertThat(window.getContent())
        .extracting(SlotStatsSample::slotId)
        .containsExactlyInAnyOrder("s-redis", "s-minio");
  }

  @Test
  @DisplayName("samples: identical sampledAt rows paginate stably by id (no dup, no loss)")
  void identicalSampledAtRowsPaginateStably() {

    transactionTemplate.executeWithoutResult(
        tx -> {
          sampleRepository.save(sample("s-a", ALICE.userId(), "redis", BASE, 1L, null, null));
          sampleRepository.save(sample("s-b", ALICE.userId(), "redis", BASE, 2L, null, null));
          sampleRepository.save(sample("s-c", ALICE.userId(), "redis", BASE, 3L, null, null));
        });
    AuthContext.set(ALICE);

    Page<SlotStatsSample> page0 =
        slotStatsService.pageSamples(
            fullQuery(null, List.of(), null, null, 0, 2, "sampledAt", true, null), ALICE);
    Page<SlotStatsSample> page1 =
        slotStatsService.pageSamples(
            fullQuery(null, List.of(), null, null, 1, 2, "sampledAt", true, null), ALICE);

    assertThat(page0.getContent()).hasSize(2);
    assertThat(page1.getContent()).hasSize(1);
    Set<String> seen = new HashSet<>();
    page0.forEach(row -> seen.add(row.slotId()));
    page1.forEach(row -> seen.add(row.slotId()));
    assertThat(seen).containsExactlyInAnyOrder("s-a", "s-b", "s-c");
    assertThat(page0.getContent().get(0).slotId()).isEqualTo("s-a");
    assertThat(page0.getContent().get(1).slotId()).isEqualTo("s-b");
  }

  @Test
  @DisplayName("samples DTO mapping: extraJson -> JsonNode, sentinels (-1/unknown) pass through")
  void sampleDtoMappingProjectSentinelsAndExtra() {
    transactionTemplate.executeWithoutResult(
        tx ->
            sampleRepository.save(
                sample("s-x", ALICE.userId(), "mysql", BASE, -1L, "unknown", "{\"rows\":\"12\"}")));
    AuthContext.set(ALICE);

    Page<SlotStatsSample> page =
        slotStatsService.pageSamples(query(null, List.of(), null, null), ALICE);

    assertThat(page.getContent()).hasSize(1);
    SlotStatsSample row = page.getContent().get(0);
    assertThat(row.docCount()).isEqualTo(-1L);
    assertThat(row.sizeBytes()).isEqualTo("unknown");
    assertThat(row.extra().get("rows").asText()).isEqualTo("12");
    assertThat(row.owner()).isEqualTo(ALICE.userId());
    assertThat(row.tenantId()).isEqualTo("tenant-1");
    assertThat(row.agentId()).isEqualTo("agent-1");
  }

  @Test
  @DisplayName("hourly: USER pinned to own rows; category filter; null metric stays null")
  void hourlyOwnerIsolationCategoryFilterAndNullMetric() {
    transactionTemplate.executeWithoutResult(
        tx -> {
          hourlyRepository.save(hourly(BASE, ALICE.userId(), "postgresql", 25L, 30L));
          hourlyRepository.save(hourly(BASE, ALICE.userId(), "redis", null, null));
          hourlyRepository.save(hourly(BASE, BOB.userId(), "postgresql", 7L, 7L));
        });

    AuthContext.set(ALICE);
    Page<SlotStatsHourly> own =
        slotStatsService.pageHourly(
            fullQuery(null, List.of(), null, null, 0, 20, "hourBucket", false, BOB.userId()),
            ALICE);
    assertThat(own.getTotalElements()).isEqualTo(2);

    Page<SlotStatsHourly> redisOnly =
        slotStatsService.pageHourly(
            fullQuery(null, List.of("redis"), null, null, 0, 20, "hourBucket", false, null), ALICE);
    assertThat(redisOnly.getTotalElements()).isEqualTo(1);

    assertThat(redisOnly.getContent().get(0).docCountLastSum()).isNull();
    assertThat(redisOnly.getContent().get(0).docCountMax()).isNull();
    assertThat(redisOnly.getContent().get(0).slotCount()).isEqualTo(1L);
    assertThat(redisOnly.getContent().get(0).sampleCount()).isEqualTo(1L);

    AuthContext.set(ROOT);
    Page<SlotStatsHourly> bobOnly =
        slotStatsService.pageHourly(
            fullQuery(null, List.of(), null, null, 0, 20, "hourBucket", false, BOB.userId()), ROOT);
    assertThat(bobOnly.getTotalElements()).isEqualTo(1);
    assertThat(bobOnly.getContent().get(0).docCountLastSum()).isEqualTo(7L);
  }

  @Test
  @DisplayName("hourly: from/to closed interval on hourBucket (both bounds included)")
  void hourlyClosedIntervalOnHourBucket() {
    Instant h1 = BASE.truncatedTo(ChronoUnit.HOURS);
    Instant h2 = h1.plusSeconds(3600);
    Instant h3 = h1.plusSeconds(7200);
    transactionTemplate.executeWithoutResult(
        tx -> {
          hourlyRepository.save(hourly(h1, ALICE.userId(), "redis", 1L, 1L));
          hourlyRepository.save(hourly(h2, ALICE.userId(), "redis", 2L, 2L));
          hourlyRepository.save(hourly(h3, ALICE.userId(), "redis", 3L, 3L));
        });
    AuthContext.set(ALICE);

    Page<SlotStatsHourly> window =
        slotStatsService.pageHourly(
            fullQuery(null, List.of(), h2, h2, 0, 20, "hourBucket", false, null), ALICE);

    assertThat(window.getTotalElements()).isEqualTo(1);
    assertThat(window.getContent().get(0).hourBucket()).isEqualTo(h2);
  }

  private SlotStatsHourlyEntity hourly(
      Instant hourBucket, String owner, String category, Long lastSum, Long max) {
    SlotStatsHourlyEntity row = new SlotStatsHourlyEntity();
    row.setHourBucket(hourBucket);
    row.setOwner(owner);
    row.setTenantId("tenant-1");
    row.setAgentId("agent-1");
    row.setCategory(category);
    row.setSlotCount(1L);
    row.setSampleCount(1L);
    row.setDocCountLastSum(lastSum);
    row.setDocCountMax(max);
    return row;
  }
}
