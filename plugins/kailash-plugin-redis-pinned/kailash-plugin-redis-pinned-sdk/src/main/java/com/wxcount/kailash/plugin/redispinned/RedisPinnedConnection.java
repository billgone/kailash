/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redispinned;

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
 * redis-pinned slot's structured connection (category="redis-pinned", {@link ResourceConnection}
 * subclass) — the shape of this class carried in the slot-level {@code connection} field (slotted
 * resource routed through the proxy).
 *
 * <p>Class + fields instead of a record: a record cannot extend the abstract base class; the
 * creator constructor is the Jackson deserialization entry (base {@code scheme}/{@code host}/{@code
 * port} are filled afterwards through the base setters), and the full constructor is the Java-side
 * shape the driver uses at acquire.
 *
 * <p>Pure data carrier + URL derivation — no instance reads: {@code host}/{@code port} are the
 * proxy address, and {@code db} is the <b>pinned</b> db index (the resource name; server-side
 * routing is pinned at acquire). {@code db} is view-only routing information: the client cannot
 * SELECT (the proxy rejects it), so {@link #deriveUrls(SlotCredentials)} deliberately emits the
 * {@code redis} key <b>without</b> a {@code /db} segment — carrying one would suggest the client
 * may pick the db itself (same decision for redis-ns; the direct {@code redis} category is the one
 * that carries the segment).
 *
 * <p>The {@code redisAuth} key adds the userinfo segment with the per-slot ACL username
 * (two-argument AUTH — the proxy rejects single-argument AUTH outright). It exists only for the
 * username+password credential group (a token group or null credentials yields the plain key only).
 * Assembly/encoding goes exclusively through {@link ConnectionUrls}.
 *
 * <p>Value semantics (equals/hashCode over the full field set) are this class's responsibility —
 * the base deliberately declares neither (see the base javadoc). No credential ever enters an
 * instance of this class, so the default {@code toString()} is safe.
 *
 * @author kailash-plugin-redis-pinned
 * @since 0.5.26
 */
@JsonTypeName("redis-pinned")
public class RedisPinnedConnection extends ResourceConnection {

  /** The pinned db index (view-only routing information — the client cannot SELECT). */
  @Schema(
      description =
          "The pinned db index (the resource name) - view-only routing information; the proxy "
              + "pins the db server-side and rejects SELECT, so the redis URL key carries no /db "
              + "segment.")
  private final Integer db;

  /**
   * Creator constructor — the Jackson deserialization entry (category-specific fields only; the
   * base trio arrives through the base setters).
   */
  public RedisPinnedConnection(@JsonProperty("db") Integer db) {
    super(null, null, null);
    this.db = db;
  }

  /**
   * Full constructor — the Java-side construction shape the driver uses at acquire (base fields via
   * super).
   */
  public RedisPinnedConnection(String scheme, String host, Integer port, Integer db) {
    super(scheme, host, port);
    this.db = db;
  }

  @Override
  public String category() {
    return "redis-pinned";
  }

  /**
   * Derives the category's url key set from this connection + this call's credentials — computed at
   * the exit, never persisted (see {@code SpecModule#urlsOf}).
   *
   * @param credentials the slot's credentials (null or a token group = the plain key only)
   * @return ordered key → URL map ({@code redis} <b>without</b> a {@code /db} segment, {@code
   *     redisAuth?})
   */
  @SuppressWarnings("PMD.UseConcurrentHashMap")
  public Map<String, String> deriveUrls(SlotCredentials credentials) {

    boolean userPass = credentials != null && credentials.username() != null;
    String user = userPass ? credentials.username() : null;
    String password = userPass ? credentials.password() : null;
    String redis = scheme() + "://" + ConnectionUrls.hostPort(host(), port());

    Map<String, String> urls = new LinkedHashMap<>();
    urls.put("redis", redis);
    if (userPass) {
      urls.put("redisAuth", ConnectionUrls.withUserinfo(redis, user, password));
    }
    return urls;
  }

  /** The pinned db index (view-only). */
  @JsonProperty("db")
  public Integer db() {
    return db;
  }

  /** Value semantics over the full field set — see the class javadoc. */
  @Override
  public boolean equals(Object o) {
    return o instanceof RedisPinnedConnection other
        && Objects.equals(scheme(), other.scheme())
        && Objects.equals(host(), other.host())
        && Objects.equals(port(), other.port())
        && Objects.equals(db, other.db);
  }

  @Override
  public int hashCode() {
    return Objects.hash(scheme(), host(), port(), db);
  }
}
