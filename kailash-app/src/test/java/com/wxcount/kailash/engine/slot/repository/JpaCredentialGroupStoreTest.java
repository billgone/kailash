/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import com.wxcount.common.exception.SystemException;
import com.wxcount.kailash.sdk.slot.CredentialGroupStore.GroupCredentials;
import com.wxcount.kailash.test.KailashItApplication;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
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

      "spring.datasource.url=jdbc:sqlite:target/kailash-ut/credential-group-store.db",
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
    "JpaCredentialGroupStore on real sqlite: create/find roundtrip + PK conflict throws + decrement lifecycle")
class JpaCredentialGroupStoreTest {

  private static final Path DB_PATH = Path.of("target/kailash-ut/credential-group-store.db");

  private static final String INSTANCE = "inst-1";

  private static final String TENANT_A = "tenant-a";
  private static final String TENANT_B = "tenant-b";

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

  @Autowired JpaCredentialGroupStore store;

  @Autowired PlatformTransactionManager transactionManager;

  TransactionTemplate transactionTemplate;

  @BeforeEach
  void setUpTransactionTemplate() {
    transactionTemplate = new TransactionTemplate(transactionManager);
  }

  @Test
  @DisplayName("create then find round-trips credentials; missing keys are empty")
  void createThenFindRoundTrips() {
    transactionTemplate.executeWithoutResult(
        tx -> store.create("cg-store-a", INSTANCE, TENANT_A, "user-a", "pass-a"));

    assertThat(store.find("cg-store-a", INSTANCE, TENANT_A, "user-a"))
        .contains(new GroupCredentials("user-a", "pass-a", TENANT_A));
    assertThat(store.find("cg-store-a", INSTANCE, TENANT_B, "user-a")).isEmpty();
    assertThat(store.find("cg-store-a", INSTANCE, null, "user-a")).isEmpty();
    assertThat(store.find("cg-store-a", INSTANCE, TENANT_A, "user-a-missing")).isEmpty();
    assertThat(store.find("cg-store-none", INSTANCE, TENANT_A, "user-a")).isEmpty();
  }

  @Test
  @DisplayName(
      "duplicate (category, instance, tenant, username) create throws DataIntegrityViolationException, no silent overwrite")
  void duplicateCreateThrowsDataIntegrityViolation() {
    transactionTemplate.executeWithoutResult(
        tx -> store.create("cg-store-b", INSTANCE, TENANT_A, "user-b", "pass-b-first"));

    assertThatThrownBy(
            () ->
                transactionTemplate.executeWithoutResult(
                    tx ->
                        store.create("cg-store-b", INSTANCE, TENANT_A, "user-b", "pass-b-second")))
        .isInstanceOf(DataIntegrityViolationException.class);

    assertThat(store.find("cg-store-b", INSTANCE, TENANT_A, "user-b"))
        .as("conflicting create rolled back; committed first row must keep its original password")
        .contains(new GroupCredentials("user-b", "pass-b-first", TENANT_A));

    transactionTemplate.executeWithoutResult(
        tx -> store.create("cg-store-b", INSTANCE, null, "user-b", "pass-root-first"));
    assertThatThrownBy(
            () ->
                transactionTemplate.executeWithoutResult(
                    tx -> store.create("cg-store-b", INSTANCE, null, "user-b", "pass-root-second")))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThat(store.find("cg-store-b", INSTANCE, null, "user-b"))
        .contains(new GroupCredentials("user-b", "pass-root-first", null));
  }

  @Test
  @DisplayName("decrementAndRemoveIfZero: 2->1 false, 1->0 removes row (true), find empty after")
  void decrementAndRemoveIfZeroLifecycle() {
    transactionTemplate.executeWithoutResult(
        tx -> {
          store.create("cg-store-c", INSTANCE, TENANT_A, "user-c", "pass-c");
          store.increment("cg-store-c", INSTANCE, TENANT_A, "user-c");
          store.increment("cg-store-c", INSTANCE, TENANT_A, "user-c");
        });

    boolean decrementedToOne =
        transactionTemplate.execute(
            tx -> store.decrementAndRemoveIfZero("cg-store-c", INSTANCE, TENANT_A, "user-c"));
    assertThat(decrementedToOne).as("2 -> 1: group still has a slot").isFalse();
    assertThat(store.find("cg-store-c", INSTANCE, TENANT_A, "user-c")).isPresent();

    boolean decrementedToZero =
        transactionTemplate.execute(
            tx -> store.decrementAndRemoveIfZero("cg-store-c", INSTANCE, TENANT_A, "user-c"));
    assertThat(decrementedToZero).as("1 -> 0: group reaches zero and row is removed").isTrue();
    assertThat(store.find("cg-store-c", INSTANCE, TENANT_A, "user-c"))
        .as("count=0 residue is not stored (D9: row deleted in same transaction)")
        .isEmpty();
  }

  @Test
  @DisplayName(
      "same username on two instances or two tenants are distinct groups; findInstanceNames scoped by tenant")
  void instanceIsolationAndFindInstanceNames() {
    transactionTemplate.executeWithoutResult(
        tx -> {
          store.create("cg-store-d", "inst-a", TENANT_A, "user-d", "pass-a");
          store.create("cg-store-d", "inst-b", TENANT_A, "user-d", "pass-b");
          store.create("cg-store-d", "inst-a", TENANT_B, "user-d", "pass-tenant-b");
        });

    assertThat(store.find("cg-store-d", "inst-a", TENANT_A, "user-d"))
        .contains(new GroupCredentials("user-d", "pass-a", TENANT_A));
    assertThat(store.find("cg-store-d", "inst-b", TENANT_A, "user-d"))
        .contains(new GroupCredentials("user-d", "pass-b", TENANT_A));
    assertThat(store.find("cg-store-d", "inst-a", TENANT_B, "user-d"))
        .contains(new GroupCredentials("user-d", "pass-tenant-b", TENANT_B));

    assertThat(store.findInstanceNames("cg-store-d", TENANT_A, "user-d"))
        .containsExactlyInAnyOrder("inst-a", "inst-b");
    assertThat(store.findInstanceNames("cg-store-d", TENANT_B, "user-d")).containsExactly("inst-a");
    assertThat(store.findInstanceNames("cg-store-d", null, "user-d")).isEmpty();
    assertThat(store.findInstanceNames("cg-store-d", TENANT_A, "user-none")).isEmpty();
    assertThat(store.findInstanceNames("cg-store-none", TENANT_A, "user-d")).isEmpty();
  }

  @Test
  @DisplayName("asConstraintViolation: only errorCode 19 classifies; others pass through")
  void asConstraintViolation_negativeBranches() {
    assertThat(
            SqliteConstraintViolations.asConstraintViolation(
                new RuntimeException(
                    "wrapped", new SQLException("database is locked", "HY000", 5))))
        .as("non-constraint sqlite error (SQLITE_BUSY=5) must NOT be classified as DIVE")
        .isNull();
    assertThat(
            SqliteConstraintViolations.asConstraintViolation(new IllegalStateException("io gone")))
        .as("non-SQL exception chain must NOT be classified as DIVE")
        .isNull();
    assertThat(
            SqliteConstraintViolations.asConstraintViolation(
                new RuntimeException("wrapped", new SQLException("constraint failed", null, 19))))
        .as("errorCode 19 (SQLITE_CONSTRAINT) classifies as DIVE")
        .isNotNull();
  }

  @Test
  @DisplayName("saveGroupHex/findGroupHex round-trip with overwrite and tenant isolation")
  void groupHexRoundTrips_overwrites_andNullWithoutHex() {
    transactionTemplate.executeWithoutResult(
        tx -> {
          store.create("cg-store-e", INSTANCE, TENANT_A, "user-e", "pass-e");
          store.create("cg-store-e", INSTANCE, TENANT_B, "user-e", "pass-e-b");
        });

    assertThat(store.findGroupHex("cg-store-e", INSTANCE, TENANT_A, "user-e"))
        .as("group created without hex must read back null")
        .isNull();

    transactionTemplate.executeWithoutResult(
        tx -> {
          store.saveGroupHex("cg-store-e", INSTANCE, TENANT_A, "user-e", "aaaabbbb");
          store.saveGroupHex("cg-store-e", INSTANCE, TENANT_B, "user-e", "11112222");
        });
    assertThat(store.findGroupHex("cg-store-e", INSTANCE, TENANT_A, "user-e"))
        .isEqualTo("aaaabbbb");
    assertThat(store.findGroupHex("cg-store-e", INSTANCE, TENANT_B, "user-e"))
        .isEqualTo("11112222");

    transactionTemplate.executeWithoutResult(
        tx -> store.saveGroupHex("cg-store-e", INSTANCE, TENANT_A, "user-e", "ccccdddd"));
    assertThat(store.findGroupHex("cg-store-e", INSTANCE, TENANT_A, "user-e"))
        .as("re-saving hex must overwrite (last write wins)")
        .isEqualTo("ccccdddd");
    assertThat(store.findGroupHex("cg-store-e", INSTANCE, TENANT_B, "user-e"))
        .as("other tenant's hex must stay untouched")
        .isEqualTo("11112222");

    assertThat(store.findGroupHex("cg-store-e", INSTANCE, TENANT_A, "user-e-missing")).isNull();
    assertThatThrownBy(
            () ->
                transactionTemplate.executeWithoutResult(
                    tx ->
                        store.saveGroupHex(
                            "cg-store-e", INSTANCE, TENANT_A, "user-e-missing", "aaaabbbb")))
        .as("saving hex for a missing group is inconsistent state, must fail fast")
        .isInstanceOf(SystemException.class);
  }

  @Test
  @DisplayName("groupHex is removed together with the group row on zero-count removal")
  void groupHexClearedWhenGroupRemoved() {
    transactionTemplate.executeWithoutResult(
        tx -> {
          store.create("cg-store-f", INSTANCE, TENANT_A, "user-f", "pass-f");
          store.saveGroupHex("cg-store-f", INSTANCE, TENANT_A, "user-f", "aaaabbbb");
          store.increment("cg-store-f", INSTANCE, TENANT_A, "user-f");
        });
    assertThat(store.findGroupHex("cg-store-f", INSTANCE, TENANT_A, "user-f"))
        .isEqualTo("aaaabbbb");

    boolean removed =
        transactionTemplate.execute(
            tx -> store.decrementAndRemoveIfZero("cg-store-f", INSTANCE, TENANT_A, "user-f"));
    assertThat(removed).as("1 -> 0: group row removed").isTrue();
    assertThat(store.findGroupHex("cg-store-f", INSTANCE, TENANT_A, "user-f"))
        .as("hex lives on the group row - gone when the row is gone")
        .isNull();
  }

  @Test
  @DisplayName(
      "delete is idempotent and removes the row; list returns usernames; increment missing group fails fast")
  void deleteListAndIncrementNegativeBranch() {
    transactionTemplate.executeWithoutResult(
        tx -> {
          store.create("cg-store-g", INSTANCE, TENANT_A, "user-g1", "pass-g1");
          store.create("cg-store-g", INSTANCE, TENANT_A, "user-g2", "pass-g2");
        });

    assertThat(store.list("cg-store-g", INSTANCE)).containsExactlyInAnyOrder("user-g1", "user-g2");
    assertThat(store.list("cg-store-none", INSTANCE)).isEmpty();

    assertThatThrownBy(
            () ->
                transactionTemplate.executeWithoutResult(
                    tx -> store.increment("cg-store-none", INSTANCE, TENANT_A, "user-g1")))
        .as("incrementing a missing group is inconsistent state, must fail fast")
        .isInstanceOf(SystemException.class);

    transactionTemplate.executeWithoutResult(
        tx -> store.delete("cg-store-g", INSTANCE, TENANT_A, "user-g1"));
    assertThat(store.find("cg-store-g", INSTANCE, TENANT_A, "user-g1"))
        .as("deleted group must be gone")
        .isEmpty();
    assertThat(store.list("cg-store-g", INSTANCE)).containsExactly("user-g2");

    assertThatCode(
            () ->
                transactionTemplate.executeWithoutResult(
                    tx -> store.delete("cg-store-g", INSTANCE, TENANT_A, "user-g1")))
        .doesNotThrowAnyException();
  }

  @Test
  void missingGroupMessage_labelsPlatformTenant() {

    org.assertj.core.api.Assertions.assertThatThrownBy(
            () ->
                transactionTemplate.execute(
                    tx -> store.decrementAndRemoveIfZero("cg-store-f", INSTANCE, null, "ghost")))
        .isInstanceOf(com.wxcount.common.exception.SystemException.class)
        .hasMessageContaining("<platform>");
  }
}
