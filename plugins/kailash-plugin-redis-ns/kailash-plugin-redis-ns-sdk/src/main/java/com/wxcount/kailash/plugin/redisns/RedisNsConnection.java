/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redisns;

import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.ConnectionUrls;
import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * redis-ns slot's structured connection (category="redis-ns", {@link ResourceConnection} subclass)
 * — the shape of this class carried in the slot-level {@code connection} field (non-slotted
 * resource routed through the proxy with physical-prefix isolation).
 *
 * <p>Class instead of a record: a record cannot extend the abstract base class. No
 * category-specific fields — the resource name is the slotId (never carried in the connection) and
 * the physical key prefix {@code 1|<slotId>|} never leaves the driver: consumers only ever see
 * logical keys, so neither a db index nor a prefix belongs here (unlike the direct {@code redis}
 * category, whose db index is the resource). A distinct class (not a shared one) is still required:
 * the {@code @JsonTypeName} discriminator is the per-category dispatch key.
 *
 * <p>The creator constructor is the Jackson deserialization entry (the base {@code scheme}/{@code
 * host}/{@code port} trio arrives through the base setters); the full constructor is the Java-side
 * shape the driver uses at acquire.
 *
 * <p>{@link #deriveUrls(SlotCredentials)} produces the category's url key set (design 2026-11-24
 * slot-connection redesign §3.3): the {@code redis} key <b>without</b> a {@code /db} segment (the
 * proxy pins routing; there is no client-visible db), and {@code redisAuth} with the userinfo
 * segment carrying the per-slot ACL username (two-argument AUTH — the proxy rejects single-argument
 * AUTH outright). The {@code Auth} key exists only for the username+password credential group (a
 * token group or null credentials yields the plain key only). Assembly/encoding goes exclusively
 * through {@link ConnectionUrls}.
 *
 * <p>Value semantics (equals/hashCode over the full field set) are this class's responsibility —
 * the base deliberately declares neither (see the base javadoc). No credential ever enters an
 * instance of this class, so the default {@code toString()} is safe.
 *
 * @author kailash-plugin-redis-ns
 * @since 0.5.26
 */
@JsonTypeName("redis-ns")
public class RedisNsConnection extends ResourceConnection {

  /**
   * Creator constructor — the Jackson deserialization entry (no category-specific fields; the base
   * trio arrives through the base setters).
   */
  public RedisNsConnection() {
    super(null, null, null);
  }

  /**
   * Full constructor — the Java-side construction shape the driver uses at acquire (base fields via
   * super).
   */
  public RedisNsConnection(String scheme, String host, Integer port) {
    super(scheme, host, port);
  }

  @Override
  public String category() {
    return "redis-ns";
  }

  /**
   * Derives the category's url key set from this connection + this call's credentials — computed at
   * the exit, never persisted (see {@code SpecModule#urlsOf}).
   *
   * @param credentials the slot's credentials (null or a token group = the plain key only)
   * @return ordered key → URL map ({@code redis} without a {@code /db} segment, {@code redisAuth?})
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

  /** Value semantics over the full field set (base trio only) — see the class javadoc. */
  @Override
  public boolean equals(Object o) {
    return o instanceof RedisNsConnection other
        && Objects.equals(scheme(), other.scheme())
        && Objects.equals(host(), other.host())
        && Objects.equals(port(), other.port());
  }

  @Override
  public int hashCode() {
    return Objects.hash(scheme(), host(), port());
  }
}
