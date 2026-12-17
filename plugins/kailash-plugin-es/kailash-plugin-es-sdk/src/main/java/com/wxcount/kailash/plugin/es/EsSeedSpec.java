/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.es;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.Map;

/**
 * ES slot initialization seed (category="elasticsearch").
 *
 * <p>class + fields instead of a record: a record cannot extend the abstract base class {@link
 * SeedSpec}. Fields are private final and immutable; Jackson 3 by default only recognizes getters
 * following the {@code getXxx()}/{@code isXxx()} pattern. This class's record-style accessors
 * ({@code seedDocs()} etc., no get prefix) are not auto-detected as properties on a plain class, so
 * {@link JsonProperty} is declared explicitly to pin the property names (same style as {@link
 * EsSlotSpec}).
 *
 * <p>{@code seedDocs} may be null (nullable from the first release); null is normalized to an empty
 * list at construction. {@link List} elements are {@link Map}{@code <String, Object>} carrying
 * arbitrary ES document fields ({@code content} / {@code metadata} etc.).
 *
 * @author kailash-sdk
 * @since 1.0
 */
@JsonTypeName("elasticsearch")
public class EsSeedSpec extends SeedSpec {
  @Schema(description = "Documents (arbitrary field maps) indexed into the index at provision.")
  private final List<Map<String, Object>> seedDocs;

  public EsSeedSpec(@JsonProperty("seedDocs") List<Map<String, Object>> seedDocs) {
    this.seedDocs = seedDocs == null ? List.of() : seedDocs;
  }

  @Override
  public String category() {
    return "elasticsearch";
  }

  @Override
  public int seedEntryCount() {
    return seedDocs().size();
  }

  @Override
  public boolean isEmpty() {
    return seedDocs() == null || seedDocs().isEmpty();
  }

  @JsonProperty("seedDocs")
  public List<Map<String, Object>> seedDocs() {
    return seedDocs;
  }
}
