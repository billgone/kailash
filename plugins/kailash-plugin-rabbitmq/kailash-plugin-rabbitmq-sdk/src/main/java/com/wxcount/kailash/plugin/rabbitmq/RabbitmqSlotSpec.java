/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.rabbitmq;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonSubTypes.Type;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;

/**
 * RabbitMQ slot spec (category="rabbitmq").
 *
 * <p>A class with fields instead of a record: a record cannot extend the abstract base class {@link
 * SlotSpec} (aligned with the manual-contract style of the mysql/pg plugins — record-style
 * accessors on a plain class need explicit {@link JsonProperty} annotations).
 *
 * <p><b>Nullable vhostName semantics</b> (aligned with the suffix pattern of mysql {@code
 * MysqlSlotSpec#databaseName}):
 *
 * <ul>
 *   <li>{@code null}/empty = the driver derives a purely random vhost name {@code kg-<8hex>}
 *       ({@code SlotNameDeriver})
 *   <li>when provided, it acts only as a <b>suffix</b> ({@code kg-<8hex>-<suffix>}) and must pass
 *       {@code RabbitmqIdentifierValidator.validateSuffix} (driver-side validation — Bean
 *       Validation cannot express the "validate only when non-null" predicate constraint)
 * </ul>
 *
 * <p>The nested {@code seed} field carries its own {@link JsonTypeInfo}/{@link JsonSubTypes}: when
 * nested inside acquire, the parent spec is already a concrete type, so deserialization does not
 * need a {@code category} discriminator field; {@code defaultImpl=RabbitmqSeedSpec.class}
 * guarantees that a missing {@code category} falls back to this class (same mechanism as the mysql
 * field of the same name).
 *
 * <p><b>No RabbitMQ-specific privilege-request field is invented</b>
 * (kailash/docs/superpowers/specs/2026-09-23-kailash-plugin-rabbitmq-design.md §4.1): mysql's
 * {@code createSchemaPrivilege} answers whether the group user may create databases across the
 * instance; in RabbitMQ, declaring inside a vhost only requires that vhost's configure permission,
 * and the group user is already granted full {@code .*} on every vhost of the group — there is no
 * "extra privilege" tier to request.
 *
 * @author kailash-sdk
 * @since 1.0
 */
@JsonTypeName("rabbitmq")
public class RabbitmqSlotSpec extends SlotSpec {
  /**
   * vhost name suffix (nullable — null/empty = the driver derives a purely random kg-&lt;8hex&gt;
   * name; when provided it must pass {@code RabbitmqIdentifierValidator.validateSuffix}).
   */
  @Schema(
      description =
          "Optional vhost name suffix (null/empty = driver derives a purely random kg-<8hex> "
              + "name); validated by the driver's identifier validator when provided.")
  private final String vhostName;

  /**
   * Initialization seed (declares the exchange/queue/binding topology inside the vhost at
   * provision; nullable).
   */
  @Schema(
      description =
          "Optional seed: declarative topology (exchanges/queues/bindings) declared at provision.")
  @Valid
  @JsonTypeInfo(
      use = JsonTypeInfo.Id.NAME,
      property = "category",
      defaultImpl = RabbitmqSeedSpec.class)
  @JsonSubTypes(@Type(value = RabbitmqSeedSpec.class, name = "rabbitmq"))
  private final RabbitmqSeedSpec seed;

  public RabbitmqSlotSpec(
      @JsonProperty("vhostName") String vhostName, @JsonProperty("seed") RabbitmqSeedSpec seed) {
    this.vhostName = vhostName;
    this.seed = seed == null ? new RabbitmqSeedSpec(null, null, null) : seed;
  }

  @Override
  public String category() {
    return "rabbitmq";
  }

  /**
   * Placeholder resource name ({@code rabbitmq-pending-<slotId>}): after the driver's acquire
   * returns an AcquireResult successfully, the engine overwrites it with the final resourceName
   * (the driver writes back the full vhost name, aligned with the mysql precedent and the {@link
   * SlotSpec#resourceName} javadoc mechanism).
   */
  @Override
  public String resourceName(String slotId) {
    return "rabbitmq-pending-" + slotId;
  }

  /** vhost name suffix. */
  @JsonProperty("vhostName")
  public String vhostName() {
    return vhostName;
  }

  /**
   * Seed sub-spec (the rabbitmq implementation of the polymorphic {@link SlotSpec#seed()} contract;
   * JSON property {@code "seed"}).
   */
  @Override
  @JsonProperty("seed")
  public RabbitmqSeedSpec seed() {
    return seed;
  }
}
