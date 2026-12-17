/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.demo;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonSubTypes.Type;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;

/**
 * Demo slot spec (category="demo") — the spec DTO of the in-memory demo plugin, which also serves
 * as the reference template for third-party plugins.
 *
 * <p>Handwritten contract style aligned with {@code EsSlotSpec} (class + final fields
 * + @JsonProperty annotations): a record cannot extend the abstract base class {@link SlotSpec};
 * record-style accessors ({@code label()} and the like, without the get prefix) are not
 * automatically recognized as properties by Jackson 3 on a plain class, so {@link JsonProperty} is
 * declared explicitly.
 *
 * @author kailash-sdk
 * @since 1.0
 */
@JsonTypeName("demo")
public class DemoSlotSpec extends SlotSpec {

  @Schema(
      description =
          "Free-form pass-through label carried in the spec; the driver does not act on it "
              + "(demonstrates a category-specific pass-through field).")
  private final String label;

  /**
   * Initialization seed (nullable; null is normalized to an empty seed at construction; the
   * seed-level {@code category} may be omitted — {@code defaultImpl} covers it).
   */
  @Schema(description = "Optional seed: demo string entries delivered at provision.")
  @Valid
  @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "category", defaultImpl = DemoSeedSpec.class)
  @JsonSubTypes(@Type(value = DemoSeedSpec.class, name = "demo"))
  private final DemoSeedSpec seed;

  public DemoSlotSpec(
      @JsonProperty("label") String label, @JsonProperty("seed") DemoSeedSpec seed) {
    this.label = label;
    this.seed = seed == null ? new DemoSeedSpec(java.util.List.of()) : seed;
  }

  @Override
  public String category() {
    return "demo";
  }

  /**
   * Demo resource name (placeholder): demo has no real resource, and the placeholder is {@code
   * "demo-<slotId>"}; the driver's acquire never overwrites it via {@code AcquireResult} (demo
   * keeps the name), so the initial name the engine persists is the final name.
   *
   * @param slotId the slot ID assigned by the engine
   * @return the placeholder resource name
   */
  @Override
  public String resourceName(String slotId) {
    return "demo-" + slotId;
  }

  @JsonProperty("label")
  public String label() {
    return label;
  }

  @Override
  @JsonProperty("seed")
  public DemoSeedSpec seed() {
    return seed;
  }
}
