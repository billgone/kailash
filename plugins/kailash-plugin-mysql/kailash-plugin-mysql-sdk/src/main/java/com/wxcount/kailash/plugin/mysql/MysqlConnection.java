/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql;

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
 * Structured connection for MySQL slots (category="mysql", a {@link ResourceConnection} subclass) —
 * this class is the shape of the slot's top-level {@code connection} field.
 *
 * <p>Class + fields instead of a record: a record cannot extend the abstract base class (same shape
 * as {@link MysqlSlotSpec}); the creator constructor is the Jackson deserialization entry (base
 * {@code scheme}/{@code host}/{@code port} are filled afterwards through the base setters), and the
 * full constructor is the Java-side shape the driver uses at acquire.
 *
 * <p>Pure data carrier + URL derivation — no instance reads: {@code host}/{@code port} come from
 * the bound instance, {@code database} from the slot's resource name.
 *
 * <p>{@link #deriveUrls(SlotCredentials)} produces the category's url key set (design 2026-11-24
 * slot-connection redesign §3.3). Unlike PG, <b>both</b> credential-carrying keys use the userinfo
 * shape — MySQL Connector/J reads {@code user}/{@code password} from a JDBC URL's userinfo (design
 * §5), so {@code jdbcAuth} needs no query pair. The {@code Auth} keys exist only for the
 * username+password credential group (a token group or null credentials yields the plain keys
 * only). Assembly/encoding goes exclusively through {@link ConnectionUrls} — every value is encoded
 * exactly once, never re-encoded here.
 *
 * <p>Value semantics (equals/hashCode over the full field set) are this class's responsibility —
 * the base deliberately declares neither (see the base javadoc). No credential ever enters an
 * instance of this class, so the default {@code toString()} is safe.
 *
 * @author kailash-sdk
 * @since 1.0
 */
@JsonTypeName("mysql")
public class MysqlConnection extends ResourceConnection {

  /** Database name the slot connects to (the slot's resource name; the driver always sets it). */
  @Schema(description = "Database name the slot connects to (the slot's resource name).")
  private final String database;

  /**
   * Creator constructor — the Jackson deserialization entry (category-specific fields only; the
   * base trio arrives through the base setters).
   */
  public MysqlConnection(@JsonProperty("database") String database) {
    super(null, null, null);
    this.database = database;
  }

  /**
   * Full constructor — the Java-side construction shape the driver uses at acquire (base fields via
   * super).
   */
  public MysqlConnection(String scheme, String host, Integer port, String database) {
    super(scheme, host, port);
    this.database = database;
  }

  @Override
  public String category() {
    return "mysql";
  }

  /**
   * Derives the category's url key set from this connection + this call's credentials — computed at
   * the exit, never persisted (see {@code SpecModule#urlsOf}).
   *
   * @param credentials the slot's credentials (null or a token group = the plain keys only)
   * @return ordered key → URL map ({@code jdbc}, {@code jdbcAuth?}, {@code mysql}, {@code
   *     mysqlAuth?}, {@code sqlalchemyPymysql}, {@code sqlalchemyMysqldb}, {@code
   *     sqlalchemyMysqlconnector})
   */
  @SuppressWarnings("PMD.UseConcurrentHashMap")
  public Map<String, String> deriveUrls(SlotCredentials credentials) {

    boolean userPass = credentials != null && credentials.username() != null;
    String user = userPass ? credentials.username() : null;
    String password = userPass ? credentials.password() : null;
    String path = "/" + ConnectionUrls.encode(database);

    Map<String, String> urls = new LinkedHashMap<>();
    String jdbc = "jdbc:" + scheme() + "://" + ConnectionUrls.hostPort(host(), port()) + path;
    urls.put("jdbc", jdbc);
    if (userPass) {
      urls.put("jdbcAuth", ConnectionUrls.withUserinfo(jdbc, user, password));
    }
    String mysql = scheme() + "://" + ConnectionUrls.hostPort(host(), port()) + path;
    urls.put("mysql", mysql);
    if (userPass) {
      urls.put("mysqlAuth", ConnectionUrls.withUserinfo(mysql, user, password));
    }
    urls.put(
        "sqlalchemyPymysql",
        scheme() + "+pymysql://" + ConnectionUrls.hostPort(host(), port()) + path);
    urls.put(
        "sqlalchemyMysqldb",
        scheme() + "+mysqldb://" + ConnectionUrls.hostPort(host(), port()) + path);
    urls.put(
        "sqlalchemyMysqlconnector",
        scheme() + "+mysqlconnector://" + ConnectionUrls.hostPort(host(), port()) + path);
    return urls;
  }

  /** Database name the slot connects to. */
  @JsonProperty("database")
  public String database() {
    return database;
  }

  /** Value semantics over the full field set — see the class javadoc. */
  @Override
  public boolean equals(Object o) {
    return o instanceof MysqlConnection other
        && Objects.equals(scheme(), other.scheme())
        && Objects.equals(host(), other.host())
        && Objects.equals(port(), other.port())
        && Objects.equals(database, other.database);
  }

  @Override
  public int hashCode() {
    return Objects.hash(scheme(), host(), port(), database);
  }
}
