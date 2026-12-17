/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import com.wxcount.kailash.engine.slot.facade.SlotStatsFacade;
import com.wxcount.kailash.test.KailashItApplication;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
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

      "spring.datasource.url=jdbc:sqlite:target/kailash-ut/slot-stats-rollup-repo.db",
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
    "SlotStats rollup on real sqlite: claim-by-hour mutex, empty-hour advance, per-hour idempotency")
class SlotStatsRollupRepositoryTest {

  private static final Path DB_PATH = Path.of("target/kailash-ut/slot-stats-rollup-repo.db");

  private static final Instant BASE =
      Instant.now().truncatedTo(java.time.temporal.ChronoUnit.HOURS);

  private static final Instant H0 = BASE;

  private static final Instant H1 = BASE.plusSeconds(3600);

  private static final Instant H2 = BASE.plusSeconds(7200);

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

  @Autowired SlotStatsSampleRepository sampleRepository;

  @Autowired SlotStatsHourlyRepository hourlyRepository;

  @Autowired SlotStatsRollupStateRepository rollupStateRepository;

  @Autowired SlotStatsFacade slotStatsFacade;

  @Autowired PlatformTransactionManager transactionManager;

  TransactionTemplate transactionTemplate;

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
          idle.setLastAttemptedHour(BASE);
          rollupStateRepository.save(idle);
        });
  }

  private SlotStatsSampleEntity sample(
      String slotId,
      String owner,
      String tenantId,
      String agentId,
      String category,
      Instant sampledAt,
      long docCount) {
    SlotStatsSampleEntity row = new SlotStatsSampleEntity();
    row.setSlotId(slotId);
    row.setOwner(owner);
    row.setTenantId(tenantId);
    row.setAgentId(agentId);
    row.setCategory(category);
    row.setSampledAt(sampledAt);
    row.setDocCount(docCount);
    return row;
  }

  private void seedStateAt(Instant lastAttemptedHour) {
    transactionTemplate.executeWithoutResult(
        tx -> {
          SlotStatsRollupStateEntity state = new SlotStatsRollupStateEntity();
          state.setId(1L);
          state.setLastAttemptedHour(lastAttemptedHour);
          rollupStateRepository.save(state);
        });
  }

  private Instant readWatermark() {
    return transactionTemplate.execute(
        tx ->
            rollupStateRepository
                .findById(1L)
                .map(SlotStatsRollupStateEntity::getLastAttemptedHour)
                .orElse(null));
  }

  @Test
  @DisplayName(
      "claimHour: prev matches -> claimed and advanced; second claim / stale prev -> rejected")
  void claimHourConditionalUpdateMutex() {
    seedStateAt(H0);

    boolean first = transactionTemplate.execute(tx -> slotStatsFacade.rollupHour(H1));
    assertThat(first).as("first claim on hour H1 (prev = H0) must succeed").isTrue();
    assertThat(readWatermark()).as("watermark must advance to H1 after claim").isEqualTo(H1);

    boolean second = transactionTemplate.execute(tx -> slotStatsFacade.rollupHour(H1));
    assertThat(second).as("re-claim of H1 after watermark advanced must fail").isFalse();

    boolean stalePrev =
        transactionTemplate.execute(tx -> slotStatsFacade.rollupHour(H2.plusSeconds(3600)));
    assertThat(stalePrev).as("claim with non-matching prev must fail").isFalse();
  }

  @Test
  @DisplayName("initRollupState: first run creates the single row (id=1) at baseline")
  void initRollupStateCreatesSingleRow() {

    transactionTemplate.executeWithoutResult(tx -> rollupStateRepository.deleteAll());
    assertThat(rollupStateRepository.count()).isZero();

    transactionTemplate.executeWithoutResult(tx -> slotStatsFacade.initRollupState(H0));

    assertThat(rollupStateRepository.count()).isEqualTo(1);
    assertThat(readWatermark()).isEqualTo(H0);
  }

  @Test
  @DisplayName("rollupHour on empty hour: no hourly rows, watermark advances, re-claim rejected")
  void emptyHourAdvancesWatermarkWithNoRows() {

    seedStateAt(H0);

    boolean claimed = transactionTemplate.execute(tx -> slotStatsFacade.rollupHour(H1));

    assertThat(claimed).isTrue();
    assertThat(hourlyRepository.findByHourBucket(H1)).isEmpty();
    assertThat(readWatermark()).isEqualTo(H1);

    Boolean reClaim = transactionTemplate.execute(tx -> slotStatsFacade.rollupHour(H1));
    assertThat(reClaim).isFalse();
  }

  @Test
  @DisplayName(
      "rollupHour: groups per (hour, owner, tenant, agent, category); redo of same hour is idempotent")
  void rollupGroupsRowsAndRedoIsIdempotent() {

    transactionTemplate.executeWithoutResult(
        tx -> {
          sampleRepository.save(
              sample("slot-a", "u1", "t1", "a1", "postgresql", H1.plusSeconds(300), 10L));
          sampleRepository.save(
              sample("slot-a", "u1", "t1", "a1", "postgresql", H1.plusSeconds(600), 20L));
          sampleRepository.save(
              sample("slot-b", "u1", "t1", "a1", "postgresql", H1.plusSeconds(420), 5L));

          sampleRepository.save(
              sample("slot-c", "u2", null, null, "redis", H1.plusSeconds(900), -1L));
          sampleRepository.save(
              sample("slot-a", "u1", "t1", "a1", "postgresql", H2.plusSeconds(300), 30L));
          SlotStatsRollupStateEntity state = new SlotStatsRollupStateEntity();
          state.setId(1L);
          state.setLastAttemptedHour(H0);
          rollupStateRepository.save(state);
        });

    transactionTemplate.executeWithoutResult(
        tx -> {
          assertThat(slotStatsFacade.rollupHour(H1)).isTrue();
          assertThat(slotStatsFacade.rollupHour(H2)).isTrue();
        });

    List<SlotStatsHourlyEntity> hour1Rows = hourlyRepository.findByHourBucket(H1);
    assertThat(hour1Rows).hasSize(2);
    SlotStatsHourlyEntity pgRow =
        hour1Rows.stream()
            .filter(r -> "postgresql".equals(r.getCategory()))
            .findFirst()
            .orElseThrow();
    assertThat(pgRow.getOwner()).isEqualTo("u1");
    assertThat(pgRow.getTenantId()).isEqualTo("t1");
    assertThat(pgRow.getAgentId()).isEqualTo("a1");
    assertThat(pgRow.getSlotCount()).isEqualTo(2L);
    assertThat(pgRow.getSampleCount()).isEqualTo(3L);
    assertThat(pgRow.getDocCountLastSum()).isEqualTo(25L);
    assertThat(pgRow.getDocCountMax()).isEqualTo(20L);
    SlotStatsHourlyEntity redisRow =
        hour1Rows.stream().filter(r -> "redis".equals(r.getCategory())).findFirst().orElseThrow();
    assertThat(redisRow.getTenantId()).isNull();
    assertThat(redisRow.getAgentId()).isNull();
    assertThat(redisRow.getSlotCount()).isEqualTo(1L);
    assertThat(redisRow.getSampleCount()).isEqualTo(1L);
    assertThat(redisRow.getDocCountLastSum())
        .as("all-sentinel group must fall null, not 0")
        .isNull();
    assertThat(redisRow.getDocCountMax()).as("all-sentinel group must fall null, not 0").isNull();

    List<SlotStatsHourlyEntity> hour2Rows = hourlyRepository.findByHourBucket(H2);
    assertThat(hour2Rows).hasSize(1);
    assertThat(hour2Rows.get(0).getDocCountLastSum()).isEqualTo(30L);

    transactionTemplate.executeWithoutResult(
        tx ->
            rollupStateRepository
                .findById(1L)
                .ifPresent(
                    state -> {
                      state.setLastAttemptedHour(H0);
                      rollupStateRepository.save(state);
                    }));
    boolean redo = transactionTemplate.execute(tx -> slotStatsFacade.rollupHour(H1));

    assertThat(redo).isTrue();
    List<SlotStatsHourlyEntity> afterRedo = hourlyRepository.findByHourBucket(H1);
    assertThat(afterRedo).hasSize(2);
    assertThat(
            afterRedo.stream()
                .filter(r -> "postgresql".equals(r.getCategory()))
                .findFirst()
                .orElseThrow()
                .getDocCountLastSum())
        .isEqualTo(25L);
  }

  @Test
  @DisplayName(
      "rollupHour window is [hour, hour+1h): exact next-hour sample excluded from previous hour")
  void aggregationWindowHalfOpenOnNextHour() {

    transactionTemplate.executeWithoutResult(
        tx -> {
          sampleRepository.save(
              sample("slot-a", "u1", "t1", "a1", "postgresql", H1.minusSeconds(60), 1L));
          sampleRepository.save(
              sample("slot-a", "u1", "t1", "a1", "postgresql", H2.minusSeconds(60), 2L));
          sampleRepository.save(sample("slot-a", "u1", "t1", "a1", "postgresql", H2, 3L));
          seedStateAt(H0);
        });

    transactionTemplate.executeWithoutResult(
        tx -> assertThat(slotStatsFacade.rollupHour(H1)).isTrue());

    List<SlotStatsHourlyEntity> hour1Rows = hourlyRepository.findByHourBucket(H1);
    assertThat(hour1Rows).hasSize(1);
    assertThat(hour1Rows.get(0).getSampleCount()).isEqualTo(1L);
    assertThat(hour1Rows.get(0).getDocCountLastSum()).isEqualTo(2L);

    transactionTemplate.executeWithoutResult(
        tx -> assertThat(slotStatsFacade.rollupHour(H2)).isTrue());

    List<SlotStatsHourlyEntity> hour2Rows = hourlyRepository.findByHourBucket(H2);
    assertThat(hour2Rows).hasSize(1);
    assertThat(hour2Rows.get(0).getSampleCount()).isEqualTo(1L);
    assertThat(hour2Rows.get(0).getDocCountLastSum()).isEqualTo(3L);
  }

  @Test
  @DisplayName("deleteByHourBucket: removes exactly that hour's rows, other hours untouched")
  void deleteByHourBucketKeepsOtherHours() {

    transactionTemplate.executeWithoutResult(
        tx -> {
          SlotStatsHourlyEntity hour1 = new SlotStatsHourlyEntity();
          hour1.setHourBucket(H1);
          hour1.setOwner("u1");
          hour1.setSlotCount(1L);
          hour1.setSampleCount(1L);
          hourlyRepository.save(hour1);
          SlotStatsHourlyEntity hour2 = new SlotStatsHourlyEntity();
          hour2.setHourBucket(H2);
          hour2.setOwner("u1");
          hour2.setSlotCount(1L);
          hour2.setSampleCount(1L);
          hourlyRepository.save(hour2);
        });

    transactionTemplate.executeWithoutResult(tx -> hourlyRepository.deleteByHourBucket(H1));

    assertThat(hourlyRepository.findByHourBucket(H1)).isEmpty();
    assertThat(hourlyRepository.findByHourBucket(H2)).hasSize(1);
  }
}
