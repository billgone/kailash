/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.chrome;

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
 * Structured connection for Chrome slots (category="chrome", a {@link ResourceConnection} subclass)
 * — this class is the shape of the slot's top-level {@code connection} field.
 *
 * <p>Class + fields instead of a record: a record cannot extend the abstract base class; the
 * creator constructor is the Jackson deserialization entry (base {@code scheme}/{@code host}/{@code
 * port} are filled afterwards through the base setters), and the full constructor is the Java-side
 * shape the driver uses at acquire.
 *
 * <p>Pure data carrier + URL derivation — no instance reads: {@code host}/{@code port} are the CDP
 * relay's address (the kailash host + relay port), and {@code path} is this slot's relay endpoint
 * ({@code /api/slots/<slotId>/cdp} — slotId comes from the acquire, not from the instance).
 *
 * <p>{@link #deriveUrls(SlotCredentials)} produces the category's url key set (design 2026-11-24
 * slot-connection redesign §3.3): {@code http} and {@code ws}, both carrying the full relay path —
 * {@code ws} is {@code http} with the scheme swapped ({@code http}→{@code ws}, {@code https}→{@code
 * wss}). Mainstream CDP clients connect through the {@code ws} key; the {@code http} key is for
 * debugging only — their HTTP auto-discovery is incompatible with the relay's path (design §8). CDP
 * has no credential semantics (the relay authorizes by Bearer token), so there is no
 * credential-carrying key and the always-null credentials argument is ignored.
 *
 * <p>Value semantics (equals/hashCode over the full field set) are this class's responsibility —
 * the base deliberately declares neither (see the base javadoc). No credential ever enters an
 * instance of this class, so the default {@code toString()} is safe.
 *
 * @author kailash-sdk
 * @since 1.0
 */
@JsonTypeName("chrome")
public class ChromeConnection extends ResourceConnection {

  /**
   * The slot's relay endpoint path ({@code /api/slots/<slotId>/cdp}; the driver always sets it,
   * leading slash included).
   */
  @Schema(
      description =
          "The slot's CDP relay endpoint path (/api/slots/<slotId>/cdp) - carried in full by both "
              + "the http and ws URL keys.")
  private final String path;

  /**
   * Creator constructor — the Jackson deserialization entry (category-specific fields only; the
   * base trio arrives through the base setters).
   */
  public ChromeConnection(@JsonProperty("path") String path) {
    super(null, null, null);
    this.path = path;
  }

  /**
   * Full constructor — the Java-side construction shape the driver uses at acquire (base fields via
   * super).
   */
  public ChromeConnection(String scheme, String host, Integer port, String path) {
    super(scheme, host, port);
    this.path = path;
  }

  @Override
  public String category() {
    return "chrome";
  }

  /**
   * Derives the category's url key set from this connection + this call's credentials — computed at
   * the exit, never persisted (see {@code SpecModule#urlsOf}).
   *
   * @param credentials ignored — CDP has no credential semantics (relay authorizes by Bearer token)
   * @return ordered key → URL map ({@code http}, {@code ws} — same authority and path, scheme
   *     swapped)
   */
  @SuppressWarnings("PMD.UseConcurrentHashMap")
  public Map<String, String> deriveUrls(SlotCredentials credentials) {

    Map<String, String> urls = new LinkedHashMap<>();
    String authority = ConnectionUrls.hostPort(host(), port()) + path;
    urls.put("http", scheme() + "://" + authority);
    urls.put("ws", websocketScheme() + "://" + authority);
    return urls;
  }

  /**
   * The WebSocket counterpart of the connection scheme: {@code http}→{@code ws}, {@code
   * https}→{@code wss} (design §3.3 — the swap is scheme-wide, path untouched).
   */
  private String websocketScheme() {
    return "https".equals(scheme()) ? "wss" : "ws";
  }

  /** The slot's relay endpoint path. */
  @JsonProperty("path")
  public String path() {
    return path;
  }

  /** Value semantics over the full field set — see the class javadoc. */
  @Override
  public boolean equals(Object o) {
    return o instanceof ChromeConnection other
        && Objects.equals(scheme(), other.scheme())
        && Objects.equals(host(), other.host())
        && Objects.equals(port(), other.port())
        && Objects.equals(path, other.path);
  }

  @Override
  public int hashCode() {
    return Objects.hash(scheme(), host(), port(), path);
  }
}
