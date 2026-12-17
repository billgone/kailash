/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.rabbitmq;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.ConnectionUrls;
import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Structured connection for RabbitMQ slots (category="rabbitmq", a {@link ResourceConnection}
 * subclass) — this class is the shape of the slot's top-level {@code connection} field.
 *
 * <p>Class + fields instead of a record: a record cannot extend the abstract base class (same shape
 * as {@link RabbitmqSlotSpec}); the creator constructor is the Jackson deserialization entry (base
 * {@code scheme}/{@code host}/{@code port} are filled afterwards through the base setters), and the
 * full constructor is the Java-side shape the driver uses at acquire.
 *
 * <p>Pure data carrier + URL derivation — no instance reads: {@code host}/{@code port} come from
 * the bound instance, {@code vhost} from the slot's resource name, {@code managementUrl} is the
 * instance's management address passed through verbatim (a complete URL consumers use directly —
 * kept as a string by design §3.2, not decomposed and not part of the url key set).
 *
 * <p>{@link #deriveUrls(SlotCredentials)} produces the category's url key set (design §3.3): the
 * {@code amqp} key carries the vhost as its URL path segment with {@code /} percent-encoded to
 * {@code %2F} (the AMQP default vhost's standard form) — {@link ConnectionUrls#encode} provides the
 * path-segment-safe single encoding, reused as-is; {@code amqpAuth} adds the userinfo segment. The
 * {@code Auth} key exists only for the username+password credential group (a token group or null
 * credentials yields the plain key only).
 *
 * <p>Value semantics (equals/hashCode over the full field set) are this class's responsibility —
 * the base deliberately declares neither (see the base javadoc). No credential ever enters an
 * instance of this class, so the default {@code toString()} is safe.
 *
 * @author kailash-sdk
 * @since 1.0
 */
@JsonTypeName("rabbitmq")
public class RabbitmqConnection extends ResourceConnection {

  /** The slot's vhost (the slot's resource name; the driver always sets it). */
  @Schema(description = "The slot's vhost (the slot's resource name; \"/\" = the default vhost).")
  private final String vhost;

  /**
   * The instance's management-plugin address (complete URL, verbatim from the instance
   * registration; nullable when the instance registers none).
   */
  @Schema(
      description =
          "The instance's management-plugin address (complete URL, passed through verbatim; "
              + "nullable).")
  private final String managementUrl;

  /**
   * Creator constructor — the Jackson deserialization entry (category-specific fields only; the
   * base trio arrives through the base setters).
   */
  public RabbitmqConnection(
      @JsonProperty("vhost") String vhost, @JsonProperty("managementUrl") String managementUrl) {
    super(null, null, null);
    this.vhost = vhost;
    this.managementUrl = managementUrl;
  }

  /**
   * Full constructor — the Java-side construction shape the driver uses at acquire (base fields via
   * super).
   */
  public RabbitmqConnection(
      String scheme, String host, Integer port, String vhost, String managementUrl) {
    super(scheme, host, port);
    this.vhost = vhost;
    this.managementUrl = managementUrl;
  }

  @Override
  public String category() {
    return "rabbitmq";
  }

  /**
   * Derives the category's url key set from this connection + this call's credentials — computed at
   * the exit, never persisted (see {@code SpecModule#urlsOf}).
   *
   * @param credentials the slot's credentials (null or a token group = the plain key only)
   * @return ordered key → URL map ({@code amqp}, {@code amqpAuth?})
   */
  @SuppressWarnings("PMD.UseConcurrentHashMap")
  public Map<String, String> deriveUrls(SlotCredentials credentials) {

    boolean userPass = credentials != null && credentials.username() != null;
    String user = userPass ? credentials.username() : null;
    String password = userPass ? credentials.password() : null;

    String amqp =
        scheme()
            + "://"
            + ConnectionUrls.hostPort(host(), port())
            + "/"
            + ConnectionUrls.encode(vhost);

    Map<String, String> urls = new LinkedHashMap<>();
    urls.put("amqp", amqp);
    if (userPass) {
      urls.put("amqpAuth", ConnectionUrls.withUserinfo(amqp, user, password));
    }
    return urls;
  }

  /** The slot's vhost. */
  @JsonProperty("vhost")
  public String vhost() {
    return vhost;
  }

  /** The instance's management-plugin address (nullable — see the field javadoc). */
  @JsonProperty("managementUrl")
  public String managementUrl() {
    return managementUrl;
  }

  /** Value semantics over the full field set — see the class javadoc. */
  @Override
  public boolean equals(Object o) {
    return o instanceof RabbitmqConnection other
        && Objects.equals(scheme(), other.scheme())
        && Objects.equals(host(), other.host())
        && Objects.equals(port(), other.port())
        && Objects.equals(vhost, other.vhost)
        && Objects.equals(managementUrl, other.managementUrl);
  }

  @Override
  public int hashCode() {
    return Objects.hash(scheme(), host(), port(), vhost, managementUrl);
  }
}
