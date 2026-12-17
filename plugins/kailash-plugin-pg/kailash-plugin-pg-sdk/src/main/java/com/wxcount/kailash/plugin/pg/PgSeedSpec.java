/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * PG slot initialization seed (category="postgresql").
 *
 * <p>class + fields instead of a record: a record cannot extend the abstract base class {@link
 * SeedSpec}. Fields are private final and immutable; Jackson 3 by default only recognizes getters
 * following the {@code getXxx()}/{@code isXxx()} pattern. This class's record-style accessors
 * ({@code seedSql()} etc., no get prefix) are not auto-detected as properties on a plain class, so
 * {@link JsonProperty} is declared explicitly to pin the property names (same style as {@code
 * EsSlotSpec}).
 *
 * <p>{@code seedSql} may be null (nullable from the first release); null is normalized to an empty
 * list at construction. Non-null input is defensively copied ({@link List#copyOf}) into an
 * immutable list; null elements are rejected explicitly ({@link BadRequestException} with an index
 * message - {@code List.copyOf} throws a bare NPE with no message on a null element, triggered by
 * deserializing a JSON {@code [null]}; the bare NPE cannot locate the element and would pass a null
 * SQL through to the driver for execution). {@link List} elements are single SQL statements (any
 * SQL: create tables / create extensions / load data).
 *
 * <p>Failure semantics
 * (kailash/docs/superpowers/specs/2026-08-07-kailash-pg-driver-and-lifecycle-hardening-design.md
 * §5.4): seedSql has **no transaction rollback** - PG DDL commits implicitly, and seedSql is
 * arbitrary SQL that Kailash does not parse, so it cannot be wrapped in a transaction. Each {@link
 * List} element runs **independently, in order**: the driver commits each one separately with
 * {@code jdbc.execute(sql)}; if any element fails, the already-successful elements are already
 * committed, the slot is marked FAILED, and the leftover dirty schema is cleaned up explicitly via
 * {@code release} ({@code DROP IF EXISTS CASCADE}).
 *
 * @author kailash-sdk
 * @since 1.0
 */
@JsonTypeName("postgresql")
public class PgSeedSpec extends SeedSpec {
  @Schema(
      description =
          "SQL statements executed sequentially and independently (no transaction rollback) "
              + "inside the schema at provision.")
  private final List<String> seedSql;

  public PgSeedSpec(@JsonProperty("seedSql") List<String> seedSql) {
    this.seedSql = normalizeSeedSql(seedSql);
  }

  @Override
  public String category() {
    return "postgresql";
  }

  @Override
  public int seedEntryCount() {
    return seedSql.size();
  }

  @Override
  public boolean isEmpty() {
    return seedSql.isEmpty();
  }

  @JsonProperty("seedSql")
  public List<String> seedSql() {
    return seedSql;
  }

  /**
   * Normalizes seedSql (null → empty list; null elements rejected explicitly, then defensive copy):
   * {@link List#copyOf} throws a bare NPE on a null element (no message - a JSON explicit {@code
   * [null]} triggers it during deserialization; the error shape is unfriendly and the element
   * cannot be located), so each element is checked first and a {@link BadRequestException} carrying
   * the index is thrown (no silently dropping data - a null SQL passed through to the driver would
   * NPE bare or fail obscurely; the caller is expected to fix its input).
   */
  private static List<String> normalizeSeedSql(List<String> seedSql) {
    if (seedSql == null) {
      return List.of();
    }
    for (int i = 0; i < seedSql.size(); i++) {
      if (seedSql.get(i) == null) {
        throw new BadRequestException(
            SystemErrorCode.INVALID_ARGUMENT, "seedSql must not contain null elements: index=" + i);
      }
    }
    return List.copyOf(seedSql);
  }
}
