/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * Seed for initializing a MySQL slot (category="mysql").
 *
 * <p>A class with fields instead of a record: a record cannot extend the abstract base class {@link
 * SeedSpec}. Fields are private final and immutable; Jackson 3 by default only recognizes getters
 * following the {@code getXxx()}/{@code isXxx()} pattern, and this class's record-style accessors
 * ({@code seedSql()} and the like, without the get prefix) are not automatically recognized as
 * properties on a plain class, so {@link JsonProperty} is declared explicitly to pin the property
 * names (aligned with the pg plugin style).
 *
 * <p>{@code seedSql} is nullable (nullable from the initial release); null is normalized to an
 * empty list at construction, and non-null input is defensively copied ({@link List#copyOf}) into
 * an immutable list with null elements explicitly rejected ({@link BadRequestException} with an
 * index-bearing message — {@code List.copyOf} throws a bare NPE with no message on null elements,
 * which JSON {@code [null]} deserialization triggers; the bare NPE cannot locate the element and
 * would pass null SQL through to the driver for execution). Each {@link List} element is a single
 * SQL string (any SQL: table creation / data loading).
 *
 * <p>Failure semantics (aligned with the pg precedent): seedSql is <b>not rolled back as a
 * transaction</b> — MySQL DDL commits implicitly, and seedSql is arbitrary SQL that Kailash does
 * not parse, so it cannot be wrapped in a transaction. Each {@link List} element is <b>executed
 * independently, in order</b>: the driver submits them one by one; if any element fails, the
 * already-executed elements remain applied, the slot is marked FAILED, and the leftover dirty
 * database is cleaned up explicitly via {@code release}.
 *
 * @author kailash-sdk
 * @since 1.0
 */
@JsonTypeName("mysql")
public class MysqlSeedSpec extends SeedSpec {
  @Schema(
      description =
          "SQL statements executed sequentially and independently (no transaction rollback) "
              + "inside the database at provision.")
  private final List<String> seedSql;

  public MysqlSeedSpec(@JsonProperty("seedSql") List<String> seedSql) {
    this.seedSql = normalizeSeedSql(seedSql);
  }

  @Override
  public String category() {
    return "mysql";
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
   * Normalizes seedSql (null → empty list; null elements explicitly rejected, then defensive copy):
   * {@link List#copyOf} throws a bare NPE on null elements (no message — JSON {@code [null]}
   * deserialization triggers it directly, an unfriendly error form that cannot locate the offending
   * element), so each element is checked first and a {@link BadRequestException} carrying the index
   * is thrown (no silent data loss — null SQL passed through to the driver would cause a bare NPE
   * or an obscure failure; the caller fixes the input).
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
