/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Structured-connection base for slots (oneOf, dispatched by the {@code category} discriminator
 * field) — the {@code connection} half of the slot's top-level connection trio {@code
 * connection}/{@code urls}.
 *
 * <p>The engine knows no concrete connection subclass — the base class carries no subclass list;
 * whichever {@code category} is written in the JSON, the payload dispatches to that subclass (e.g.
 * {@code PgConnection} / {@code EsConnection}). Mechanism identical to {@link SlotSpec}: Jackson
 * {@link JsonTypeInfo} polymorphism — on serialization the {@code category} discriminator is
 * written (its value taken from the subclass's {@code @JsonTypeName}); on deserialization the value
 * dispatches back to the subclass. How subclasses become known to Jackson: each plugin provides the
 * subclass (annotated {@code @JsonTypeName}) and registers it through its {@link
 * com.wxcount.kailash.sdk.spi.SpecModule#connectionType()} — the engine ({@code
 * KailashSpecRegistrar}), the agent ({@code AgentBeanConfiguration}) and the slot-row JSON
 * converter all register from that single source.
 *
 * <p>Common fields {@code scheme}/{@code host}/{@code port} describe where the resource lives;
 * category-specific fields (PG's {@code database}/{@code searchPath}, redis's {@code db},
 * rabbitmq's {@code vhost} ...) live on the subclasses. Nullable semantics: categories without a
 * network resource (demo) carry all three as {@code null}; hatchet's {@code scheme} is {@code null}
 * (a bare {@code host:port} gRPC address has no URL scheme). Consumers that cannot use ready-made
 * URLs read fields from here instead of parsing strings — slot URLs are computed at the exit (see
 * {@code SpecModule#urlsOf}), never persisted.
 *
 * <p>Note: the annotations use the {@code com.fasterxml.jackson.annotation} package (Jackson 3
 * moved only the databind package name to {@code tools.jackson}; the annotations jar remains
 * com.fasterxml) — consistent with {@link SlotSpec}.
 *
 * <p><b>Value semantics are the subclass's responsibility</b>: the base declares no {@code
 * equals}/{@code hashCode} — a partial base implementation (common fields only) would silently
 * mis-compare two connections of the same class differing in a subclass field. Concrete subclasses
 * are value objects and must implement both over their full field set ({@code getClass()}-based,
 * comparing the base trio through the {@code scheme()}/{@code host()}/{@code port()} getters —
 * there is no base equals to delegate to) — {@link Slot}/{@link SlotView} record equality delegates
 * to component equals.
 *
 * @author kailash-sdk
 * @since 1.0
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "category")
public abstract class ResourceConnection {

  /**
   * URL scheme for this resource's protocol ({@code postgresql} / {@code mysql} / {@code amqp} /
   * {@code redis} / {@code http}; nullable — see class javadoc).
   */
  @Schema(
      description =
          "URL scheme for the resource protocol (postgresql / mysql / amqp / redis / http; null "
              + "for schemes-less categories such as hatchet gRPC).")
  private String scheme;

  /** Host of the resource endpoint (nullable for categories without a network resource). */
  @Schema(
      description =
          "Host of the resource endpoint (null for categories without a network resource).")
  private String host;

  /** Port of the resource endpoint (nullable). */
  @Schema(
      description =
          "Port of the resource endpoint (null for categories without a network resource).")
  private Integer port;

  /** No-argument constructor — the Jackson deserialization entry point. */
  protected ResourceConnection() {

  }

  /**
   * Full constructor — the Java-side construction shape drivers use at acquire.
   *
   * @param scheme URL scheme (nullable)
   * @param host resource endpoint host (nullable)
   * @param port resource endpoint port (nullable)
   */
  protected ResourceConnection(String scheme, String host, Integer port) {
    this.scheme = scheme;
    this.host = host;
    this.port = port;
  }

  /**
   * Discriminator field: the category this connection corresponds to ("postgresql" / "redis" /
   * "hatchet" etc.) — the value the {@code @JsonTypeName} on the concrete subclass carries.
   */
  public abstract String category();

  @JsonProperty("scheme")
  public String scheme() {
    return scheme;
  }

  @JsonProperty("scheme")
  public void setScheme(String scheme) {
    this.scheme = scheme;
  }

  @JsonProperty("host")
  public String host() {
    return host;
  }

  @JsonProperty("host")
  public void setHost(String host) {
    this.host = host;
  }

  @JsonProperty("port")
  public Integer port() {
    return port;
  }

  @JsonProperty("port")
  public void setPort(Integer port) {
    this.port = port;
  }
}
