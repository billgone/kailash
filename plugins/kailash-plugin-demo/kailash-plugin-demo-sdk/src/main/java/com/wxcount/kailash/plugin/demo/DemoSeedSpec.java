/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.demo;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * Seed for initializing a demo slot (category="demo"): a list of string entries for demonstration.
 *
 * <p>Handwritten contract style aligned with {@code EsSeedSpec} (class + final fields
 * + @JsonProperty annotations).
 *
 * <p>{@code entries} is nullable (null is normalized to an empty list at construction); non-null
 * input is defensively copied ({@link List#copyOf}) into an immutable list, and null elements are
 * explicitly rejected ({@link BadRequestException} with an index-bearing message — {@code
 * List.copyOf} throws a bare NPE with no message on null elements, which JSON {@code [null]}
 * deserialization triggers, leaving the offending element unlocatable).
 *
 * @author kailash-sdk
 * @since 1.0
 */
@JsonTypeName("demo")
public class DemoSeedSpec extends SeedSpec {

  /** Seed entries (nullable; null is normalized to an empty list at construction). */
  @Schema(description = "Demo string entries delivered at provision.")
  private final List<String> entries;

  public DemoSeedSpec(@JsonProperty("entries") List<String> entries) {
    this.entries = normalizeEntries(entries);
  }

  @Override
  public String category() {
    return "demo";
  }

  @Override
  public int seedEntryCount() {
    return entries.size();
  }

  @Override
  public boolean isEmpty() {
    return entries.isEmpty();
  }

  @JsonProperty("entries")
  public List<String> entries() {
    return entries;
  }

  /**
   * Normalizes entries (null → empty list; null elements explicitly rejected, then defensive copy):
   * {@link List#copyOf} throws a bare NPE on null elements (no message — JSON {@code [null]}
   * deserialization triggers it directly, an unfriendly error form that cannot locate the offending
   * element), so each element is checked first and a {@link BadRequestException} carrying the index
   * is thrown (no silent data loss; the caller fixes the input).
   */
  private static List<String> normalizeEntries(List<String> entries) {
    if (entries == null) {
      return List.of();
    }
    for (int i = 0; i < entries.size(); i++) {
      if (entries.get(i) == null) {
        throw new BadRequestException(
            SystemErrorCode.INVALID_ARGUMENT, "entries must not contain null elements: index=" + i);
      }
    }
    return List.copyOf(entries);
  }
}
