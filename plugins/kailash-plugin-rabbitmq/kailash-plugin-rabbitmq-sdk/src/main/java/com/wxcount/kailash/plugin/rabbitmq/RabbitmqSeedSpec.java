/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.rabbitmq;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.List;
import java.util.Map;

/**
 * RabbitMQ slot initialization seed (category="rabbitmq") — a declarative topology list
 * (kailash/docs/superpowers/specs/2026-09-23-kailash-plugin-rabbitmq-design.md §4.2).
 *
 * <p>Counterpart of mysql's {@code List<String> seedSql}: seeding RabbitMQ = declaring the
 * exchange/queue/binding topology. The three lists are nullable (null normalized to an empty list
 * at construction); provision declares them one by one in the fixed order exchanges → queues →
 * bindings (bindings depend on the first two existing, matching the sequential-execution semantics
 * of mysql seedSql; no topological sorting).
 *
 * <p><b>Idempotent declarations</b>: re-declaring with the same parameters is idempotent natively
 * in RabbitMQ (only a parameter mismatch yields 400) — the driver builds no dedup logic. <b>No
 * message preloading</b>: the seed only builds topology; sending messages is the consumer's own
 * business.
 *
 * <p>Failure semantics (aligned with the mysql/pg precedent): declarations run independently one by
 * one; when any one fails, the already-successful declarations have landed and the driver rethrows
 * directly — failure cleanup is owned uniformly by the engine orchestration (the provision scope
 * has no admin credentials, so the driver cannot tear down the half-built topology).
 *
 * @author kailash-sdk
 * @since 1.0
 */
@JsonTypeName("rabbitmq")
public class RabbitmqSeedSpec extends SeedSpec {

  /**
   * Exchange declaration list (nullable; null normalized to an empty list). {@code @Valid} sits on
   * the type argument rather than the container (HV000271: container-element {@code @Valid} is
   * deprecated; cascading to elements requires the type-argument position).
   */
  @Schema(
      description = "Exchange declarations (first pass of the fixed provision declaration order).")
  private final List<@Valid ExchangeDecl> exchanges;

  /** Queue declaration list (nullable; null normalized to an empty list; cascading as above). */
  @Schema(
      description = "Queue declarations (second pass of the fixed provision declaration order).")
  private final List<@Valid QueueDecl> queues;

  /**
   * Binding declaration list (nullable; null normalized to an empty list; this release only
   * supports queue destinations; cascading as above).
   */
  @Schema(
      description =
          "Binding declarations with queue destinations (last pass of the fixed provision "
              + "declaration order).")
  private final List<@Valid BindingDecl> bindings;

  public RabbitmqSeedSpec(
      @JsonProperty("exchanges") List<ExchangeDecl> exchanges,
      @JsonProperty("queues") List<QueueDecl> queues,
      @JsonProperty("bindings") List<BindingDecl> bindings) {
    this.exchanges = exchanges == null ? List.of() : List.copyOf(exchanges);
    this.queues = queues == null ? List.of() : List.copyOf(queues);
    this.bindings = bindings == null ? List.of() : List.copyOf(bindings);
  }

  @Override
  public String category() {
    return "rabbitmq";
  }

  @Override
  public int seedEntryCount() {
    return exchanges.size() + queues.size() + bindings.size();
  }

  @Override
  public boolean isEmpty() {
    return exchanges.isEmpty() && queues.isEmpty() && bindings.isEmpty();
  }

  @JsonProperty("exchanges")
  public List<ExchangeDecl> exchanges() {
    return exchanges;
  }

  @JsonProperty("queues")
  public List<QueueDecl> queues() {
    return queues;
  }

  @JsonProperty("bindings")
  public List<BindingDecl> bindings() {
    return bindings;
  }

  /**
   * Exchange declaration.
   *
   * @param name the exchange name (required)
   * @param type the exchange type (required: direct/topic/fanout/headers)
   * @param durable whether the exchange is durable
   * @param arguments extra arguments (nullable; null normalized to an empty map; e.g. x-arguments
   *     such as alternate-exchange)
   */
  public record ExchangeDecl(
      @NotBlank @JsonProperty("name") String name,
      @NotBlank @JsonProperty("type") String type,
      @JsonProperty("durable") boolean durable,
      @JsonProperty("arguments") Map<String, Object> arguments) {
    public ExchangeDecl {
      arguments = normalizeArguments(arguments);
    }
  }

  /**
   * Queue declaration.
   *
   * @param name the queue name (required)
   * @param durable whether the queue is durable
   * @param exclusive whether the queue is exclusive
   * @param autoDelete whether the queue is auto-delete
   * @param arguments extra arguments (nullable; null normalized to an empty map; e.g.
   *     x-max-length/x-message-ttl)
   */
  public record QueueDecl(
      @NotBlank @JsonProperty("name") String name,
      @JsonProperty("durable") boolean durable,
      @JsonProperty("exclusive") boolean exclusive,
      @JsonProperty("autoDelete") boolean autoDelete,
      @JsonProperty("arguments") Map<String, Object> arguments) {
    public QueueDecl {
      arguments = normalizeArguments(arguments);
    }
  }

  /**
   * Binding declaration (queue destination — exchange-to-exchange bindings are out of scope for
   * this release, tracked as a docs/18 item).
   *
   * @param source the source exchange name (required)
   * @param destination the destination queue name (required)
   * @param routingKey the routing key (nullable; null normalized to an empty string —
   *     fanout/headers semantics)
   * @param arguments extra arguments (nullable; null normalized to an empty map; e.g. x-match for
   *     headers exchanges)
   */
  public record BindingDecl(
      @NotBlank @JsonProperty("source") String source,
      @NotBlank @JsonProperty("destination") String destination,
      @JsonProperty("routingKey") String routingKey,
      @JsonProperty("arguments") Map<String, Object> arguments) {
    public BindingDecl {
      routingKey = routingKey == null ? "" : routingKey;
      arguments = normalizeArguments(arguments);
    }
  }

  /**
   * Arguments normalization (null → empty map; null values explicitly rejected): {@link Map#copyOf}
   * throws a bare NPE on null values (no message — triggered by deserializing an explicit JSON
   * {@code {"a":null}}, an unfriendly error shape that cannot pinpoint the key), so each key is
   * checked first and a {@link BadRequestException} carrying the key name is thrown instead (no
   * silent data drop — a null argument is semantically unclear to the broker; the caller must fix
   * the input).
   */
  private static Map<String, Object> normalizeArguments(Map<String, Object> arguments) {
    if (arguments == null) {
      return Map.of();
    }
    for (Map.Entry<String, Object> entry : arguments.entrySet()) {
      if (entry.getValue() == null) {
        throw new BadRequestException(
            SystemErrorCode.INVALID_ARGUMENT,
            "arguments must not contain null values: key=" + entry.getKey());
      }
    }
    return Map.copyOf(arguments);
  }
}
