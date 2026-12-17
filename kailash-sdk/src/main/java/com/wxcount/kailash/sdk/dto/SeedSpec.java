/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

/**
 * slot initialization seed (oneOf, dispatched by the {@code category} discriminator field).
 *
 * <p>Polymorphic serialization uses Jackson {@link JsonTypeInfo}: on serialization the {@code
 * category} discriminator field is written (value taken from the subclass's {@code @JsonTypeName});
 * on deserialization the {@code category} value dispatches to the concrete subclass. To add a new
 * infra type, provide the DTO (annotated {@code @JsonTypeName}) plus the SpecModule registration in
 * the plugin module.
 *
 * <p>Note: the annotation comes from the {@code com.fasterxml.jackson.annotation} package (Jackson
 * 3 only moved the databind package name to {@code tools.jackson}; the annotations jar is still
 * com.fasterxml), consistent with {@link SlotSpec}.
 *
 * <p>The {@code category} values of SeedSpec correspond to those of {@link SlotSpec}; the existing
 * nine: {@code "elasticsearch"} / {@code "postgresql"} / {@code "redis"} / {@code "redis-ns"} /
 * {@code "redis-pinned"} / {@code "mysql"} / {@code "minio"} / {@code "demo"} / {@code "rabbitmq"}.
 * Nested in the spec field of {@link com.wxcount.kailash.sdk.dto.ProvisionRequest}.
 *
 * @author kailash-sdk
 * @since 1.0
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "category")
public abstract class SeedSpec {
  /**
   * discriminator field: the category the seed corresponds to ("elasticsearch" / "postgresql"
   * etc.).
   *
   * @return the resource category string (same value space as {@link SlotSpec#category()})
   */
  public abstract String category();

  /**
   * whether the seed content is empty — the criterion the engine applies on the acquire path: true
   * (or the seed itself is null) = {@code driver.provision} is not called and the slot's final
   * state stays ALLOCATED; false = after building the shell {@code driver.provision} is called to
   * fill data, final state PROVISIONED.
   *
   * <p><b>Implementation contract</b>: false must mean "there really is data to fill" — return true
   * when the payload is null or an empty collection. Plugin constructors already normalize null
   * inputs to empty collections (e.g. pg/mysql {@code seedSql == null || seedSql.isEmpty()}), so
   * this method never throws NPE.
   *
   * <p><b>The standalone provision endpoint path does not read this method</b>: when the provision
   * endpoint is called on an ALLOCATED slot, the engine performs no isEmpty interception — an empty
   * seed still completes the ALLOCATED → PROVISIONED transition, and a driver receiving an empty
   * seed no-ops per the SPI contract. Two-phase scenarios rely on this to advance a "shell with
   * nothing to fill" to PROVISIONED delivery.
   *
   * <p><b>@JsonIgnore (same discipline as seedEntryCount/seedEntryLimit)</b>: this method is a
   * no-arg boolean getter, which Jackson auto-detects as an {@code "empty"} property — without the
   * annotation every serialized payload would carry a stray {@code "empty"} key, and under the
   * strict HTTP mapper ({@code FAIL_ON_UNKNOWN_PROPERTIES} enabled, 2026-12-17 unknown-field
   * rejection) a typed round-trip would fail with 400 ({@code UnknownFieldRejectionIT} pins the
   * REST-side rejection; the SDK-side "no {@code empty} key written" pin lives in {@code
   * SeedSpecBaseFieldsTest}). The annotation is two-directional, which also exempts the {@code
   * "empty"} keys already persisted in legacy column JSON from strict reads. A subclass that needs
   * an explicit empty flag as a JSON property (test fixtures only) must keep the override
   * {@code @JsonIgnore} and leave the explicit {@code @JsonProperty} on the creator parameter alone
   * (the read channel — removing it turns a single-parameter creator into a delegating one and
   * deserialization breaks outright) — declaring the same property explicitly on the override
   * conflicts with the base ignore and breaks both directions.
   *
   * @return true means there is no seed content to fill
   */
  @JsonIgnore
  public abstract boolean isEmpty();

  /**
   * Total number of entries this seed writes, checked against the global limit before driver calls.
   *
   * <p>The default implementation fails immediately so older plugins do not throw {@code
   * AbstractMethodError} after upgrade. Plugins must override this method and return the real entry
   * count; the default must not return 0 because that would bypass the global entry limit.
   *
   * @return entry count, or 0 when nothing is written
   * @throws SeedEntryCountUnsupportedException the plugin has not implemented entry counting and
   *     must be upgraded
   */
  @JsonIgnore
  public int seedEntryCount() {
    throw new SeedEntryCountUnsupportedException(
        "Plugin seed spec must implement seedEntryCount() during migration: "
            + getClass().getName()
            + " (category="
            + category()
            + ")");
  }

  /**
   * Plugin-specific entry limit. The default adds no restriction; the engine uses the smaller of
   * the global configured limit and this plugin limit.
   *
   * @return plugin entry limit
   */
  @JsonIgnore
  public int seedEntryLimit() {
    return Integer.MAX_VALUE;
  }
}
