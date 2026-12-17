/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.hatchet;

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
 * Structured connection for Hatchet slots (category="hatchet", a {@link ResourceConnection}
 * subclass) — this class is the shape of the slot's top-level {@code connection} field.
 *
 * <p>Class + fields instead of a record: a record cannot extend the abstract base class; the
 * creator constructor is the Jackson deserialization entry (base {@code scheme}/{@code host}/{@code
 * port} are filled afterwards through the base setters), and the full constructor is the Java-side
 * shape the driver uses at acquire.
 *
 * <p>Pure data carrier + URL derivation — no instance reads: {@code host}/{@code port} are the
 * instance's gRPC address, and {@code managementUrl} is the instance's management address passed
 * through verbatim (a complete URL consumers use directly — kept as a string by design §3.2, not
 * decomposed and not part of the url key set). The base {@code scheme} stays {@code null} for this
 * category: a bare {@code host:port} gRPC address has no URL scheme (design §3.1) — the driver
 * passes null explicitly.
 *
 * <p>{@link #deriveUrls(SlotCredentials)} produces the category's url key set (design 2026-11-24
 * slot-connection redesign §3.3): the single {@code grpc} key, the bare {@code host:port} address
 * (same shape as the pre-redesign endpoint). Deliberately <b>no</b> credential-carrying key (design
 * §10): the tenant JWT goes through the hatchet SDK's own options, not a URL — the token-group
 * credentials argument is ignored entirely here.
 *
 * <p>Value semantics (equals/hashCode over the full field set) are this class's responsibility —
 * the base deliberately declares neither (see the base javadoc). No credential ever enters an
 * instance of this class, so the default {@code toString()} is safe.
 *
 * @author kailash-sdk
 * @since 1.0
 */
@JsonTypeName("hatchet")
public class HatchetConnection extends ResourceConnection {

  /**
   * The instance's management address (complete URL, verbatim from the instance registration;
   * nullable when the instance registers none).
   */
  @Schema(
      description =
          "The instance's management address (complete URL, passed through verbatim; nullable).")
  private final String managementUrl;

  /**
   * Creator constructor — the Jackson deserialization entry (category-specific fields only; the
   * base trio arrives through the base setters).
   */
  public HatchetConnection(@JsonProperty("managementUrl") String managementUrl) {
    super(null, null, null);
    this.managementUrl = managementUrl;
  }

  /**
   * Full constructor — the Java-side construction shape the driver uses at acquire (base fields via
   * super; scheme stays null — a bare gRPC address has no URL scheme).
   */
  public HatchetConnection(String scheme, String host, Integer port, String managementUrl) {
    super(scheme, host, port);
    this.managementUrl = managementUrl;
  }

  @Override
  public String category() {
    return "hatchet";
  }

  /**
   * Derives the category's url key set from this connection + this call's credentials — computed at
   * the exit, never persisted (see {@code SpecModule#urlsOf}).
   *
   * @param credentials ignored — this category has no credential-carrying URL key (design §10)
   * @return ordered key → URL map (the single {@code grpc} key — the bare {@code host:port})
   */
  @SuppressWarnings("PMD.UseConcurrentHashMap")
  public Map<String, String> deriveUrls(SlotCredentials credentials) {

    Map<String, String> urls = new LinkedHashMap<>();
    urls.put("grpc", ConnectionUrls.hostPort(host(), port()));
    return urls;
  }

  /** The instance's management address (nullable — see the field javadoc). */
  @JsonProperty("managementUrl")
  public String managementUrl() {
    return managementUrl;
  }

  /** Value semantics over the full field set — see the class javadoc. */
  @Override
  public boolean equals(Object o) {
    return o instanceof HatchetConnection other
        && Objects.equals(scheme(), other.scheme())
        && Objects.equals(host(), other.host())
        && Objects.equals(port(), other.port())
        && Objects.equals(managementUrl, other.managementUrl);
  }

  @Override
  public int hashCode() {
    return Objects.hash(scheme(), host(), port(), managementUrl);
  }
}
