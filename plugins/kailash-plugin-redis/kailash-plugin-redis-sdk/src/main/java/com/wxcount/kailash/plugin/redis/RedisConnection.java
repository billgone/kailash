/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redis;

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
 * Structured connection for direct-connection Redis slots (category="redis", a {@link
 * ResourceConnection} subclass) — this class is the shape of the slot's top-level {@code
 * connection} field.
 *
 * <p>Class + fields instead of a record: a record cannot extend the abstract base class; the
 * creator constructor is the Jackson deserialization entry (base {@code scheme}/{@code host}/{@code
 * port} are filled afterwards through the base setters), and the full constructor is the Java-side
 * shape the driver uses at acquire.
 *
 * <p>Pure data carrier + URL derivation — no instance reads: {@code host}/{@code port} come from
 * the bound instance (direct connection — no proxy), {@code db} is the slot's db index (the
 * resource name as a number) and {@code channelPrefix} is the pub/sub channel prefix the driver
 * writes back ({@code kg_<8hex>} — 8 random hex characters with hyphens replaced by underscores;
 * nullable = none). {@code db} is always set for this category — the {@code redis} URL key
 * unconditionally carries the {@code /db} segment (a db-less URL would silently land on db 0, which
 * is wrong for this category rather than merely malformed).
 *
 * <p>{@link #deriveUrls(SlotCredentials)} produces the category's url key set (design 2026-11-24
 * slot-connection redesign §3.3): the {@code redis} key with the {@code /db} segment, and {@code
 * redisAuth} with the userinfo segment carrying the per-slot ACL username (two-argument AUTH —
 * single-argument AUTH authenticates as default and must fail). The {@code Auth} key exists only
 * for the username+password credential group (a token group or null credentials yields the plain
 * key only). Assembly/encoding goes exclusively through {@link ConnectionUrls}.
 *
 * <p>Value semantics (equals/hashCode over the full field set) are this class's responsibility —
 * the base deliberately declares neither (see the base javadoc). No credential ever enters an
 * instance of this class, so the default {@code toString()} is safe.
 *
 * @author kailash-sdk
 * @since 1.0
 */
@JsonTypeName("redis")
public class RedisConnection extends ResourceConnection {

  /** The slot's db index (the resource name as a number; the driver always sets it). */
  @Schema(description = "The slot's db index (the resource name as a number).")
  private final Integer db;

  /**
   * The pub/sub channel prefix the driver writes back ({@code kg_<8hex>} — 8 random hex characters
   * with hyphens replaced by underscores; nullable = none) — consumers derive physical channel
   * names from it.
   */
  @Schema(
      description =
          "The pub/sub channel prefix the driver writes back (kg_<8hex> — 8 random hex chars with"
              + " hyphens replaced by underscores; nullable = none).")
  private final String channelPrefix;

  /**
   * Creator constructor — the Jackson deserialization entry (category-specific fields only; the
   * base trio arrives through the base setters).
   */
  public RedisConnection(
      @JsonProperty("db") Integer db, @JsonProperty("channelPrefix") String channelPrefix) {
    super(null, null, null);
    this.db = db;
    this.channelPrefix = channelPrefix;
  }

  /**
   * Full constructor — the Java-side construction shape the driver uses at acquire (base fields via
   * super).
   */
  public RedisConnection(
      String scheme, String host, Integer port, Integer db, String channelPrefix) {
    super(scheme, host, port);
    this.db = db;
    this.channelPrefix = channelPrefix;
  }

  @Override
  public String category() {
    return "redis";
  }

  /**
   * Derives the category's url key set from this connection + this call's credentials — computed at
   * the exit, never persisted (see {@code SpecModule#urlsOf}).
   *
   * @param credentials the slot's credentials (null or a token group = the plain key only)
   * @return ordered key → URL map ({@code redis} with the {@code /db} segment, {@code redisAuth?})
   */
  @SuppressWarnings("PMD.UseConcurrentHashMap")
  public Map<String, String> deriveUrls(SlotCredentials credentials) {

    boolean userPass = credentials != null && credentials.username() != null;
    String user = userPass ? credentials.username() : null;
    String password = userPass ? credentials.password() : null;
    String redis = scheme() + "://" + ConnectionUrls.hostPort(host(), port()) + "/" + db;

    Map<String, String> urls = new LinkedHashMap<>();
    urls.put("redis", redis);
    if (userPass) {
      urls.put("redisAuth", ConnectionUrls.withUserinfo(redis, user, password));
    }
    return urls;
  }

  /** The slot's db index. */
  @JsonProperty("db")
  public Integer db() {
    return db;
  }

  /** The pub/sub channel prefix (nullable — see the field javadoc). */
  @JsonProperty("channelPrefix")
  public String channelPrefix() {
    return channelPrefix;
  }

  /** Value semantics over the full field set — see the class javadoc. */
  @Override
  public boolean equals(Object o) {
    return o instanceof RedisConnection other
        && Objects.equals(scheme(), other.scheme())
        && Objects.equals(host(), other.host())
        && Objects.equals(port(), other.port())
        && Objects.equals(db, other.db)
        && Objects.equals(channelPrefix, other.channelPrefix);
  }

  @Override
  public int hashCode() {
    return Objects.hash(scheme(), host(), port(), db, channelPrefix);
  }
}
