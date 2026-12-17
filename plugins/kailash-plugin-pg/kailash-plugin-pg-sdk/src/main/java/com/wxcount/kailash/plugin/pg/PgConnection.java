/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg;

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
 * Structured connection for PG slots (category="postgresql", a {@link ResourceConnection} subclass)
 * — this class is the shape of the slot's top-level {@code connection} field.
 *
 * <p>Class + fields instead of a record: a record cannot extend the abstract base class (same shape
 * as {@link PgSlotSpec}); the creator constructor is the Jackson deserialization entry (base {@code
 * scheme}/{@code host}/{@code port} are filled afterwards through the base setters), and the full
 * constructor is the Java-side shape the driver uses at acquire.
 *
 * <p>Pure data carrier + URL derivation — no instance reads: {@code host}/{@code port} come from
 * the bound instance, {@code database} from the instance URL's path, {@code searchPath} from the
 * slot's schema ({@code <resourceName>,public}), and {@code parameters} from the instance URL's own
 * query (e.g. {@code sslmode}). The <b>options conflict rule stays in the driver</b>: an instance
 * URL whose query already carries {@code options} is rejected at acquire (fail-fast, existing
 * behavior) — this class assumes {@code parameters} never contains {@code options} and would
 * otherwise emit a duplicate key.
 *
 * <p>{@link #deriveUrls(SlotCredentials)} produces the category's url key set (design 2026-11-24
 * slot-connection redesign §3.3) — the plain keys carry no credentials; the {@code Auth} keys exist
 * only for the username+password credential group (a token group or null credentials yields the
 * plain keys only). Two credential shapes per the client constraints (design §5/§8): {@code
 * jdbcAuth} puts {@code user}/{@code password} in the query (pgjdbc silently ignores userinfo),
 * {@code libpqAuth} uses userinfo. Assembly/encoding goes exclusively through {@link
 * ConnectionUrls} — every value is encoded exactly once, never re-encoded here. Query order: the
 * credential pair first ({@code Auth} keys only), then the instance's own {@code parameters}, then
 * the slot's {@code options} — instance parameters before slot options preserves the pre-redesign
 * URL shape.
 *
 * <p>Value semantics (equals/hashCode over the full field set) are this class's responsibility —
 * the base deliberately declares neither (see the base javadoc). No credential ever enters an
 * instance of this class, so the default {@code toString()} is safe.
 *
 * @author kailash-sdk
 * @since 1.0
 */
@JsonTypeName("postgresql")
public class PgConnection extends ResourceConnection {

  /**
   * Database name the slot connects to (from the instance URL's path; the driver always sets it).
   */
  @Schema(description = "Database name the slot connects to (from the instance URL's path).")
  private final String database;

  /**
   * The slot's search_path ({@code <resourceName>,public}; nullable — when null the {@code options}
   * parameter is omitted from every URL). Read from the stored value as-is; derivation never
   * re-computes it from the resource name.
   */
  @Schema(
      description =
          "The slot's search_path (<resourceName>,public); when null no options parameter is "
              + "emitted.")
  private final String searchPath;

  /**
   * The instance URL's own query parameters (e.g. {@code sslmode}; ordered as they appear in the
   * instance URL, nullable = none). Emitted on every URL key before the slot's {@code options}.
   */
  @Schema(
      description =
          "Query parameters carried by the instance URL itself (e.g. sslmode), emitted before the "
              + "slot's options parameter on every URL key.")
  private final Map<String, String> parameters;

  /**
   * Creator constructor — the Jackson deserialization entry (category-specific fields only; the
   * base trio arrives through the base setters).
   */
  public PgConnection(
      @JsonProperty("database") String database,
      @JsonProperty("searchPath") String searchPath,
      @JsonProperty("parameters") Map<String, String> parameters) {
    super(null, null, null);
    this.database = database;
    this.searchPath = searchPath;
    this.parameters = parameters;
  }

  /**
   * Full constructor — the Java-side construction shape the driver uses at acquire (base fields via
   * super).
   */
  public PgConnection(
      String scheme,
      String host,
      Integer port,
      String database,
      String searchPath,
      Map<String, String> parameters) {
    super(scheme, host, port);
    this.database = database;
    this.searchPath = searchPath;
    this.parameters = parameters;
  }

  @Override
  public String category() {
    return "postgresql";
  }

  /**
   * Derives the category's url key set from this connection + this call's credentials — computed at
   * the exit, never persisted (see {@code SpecModule#urlsOf}).
   *
   * @param credentials the slot's credentials (null or a token group = the plain keys only)
   * @return ordered key → URL map ({@code jdbc}, {@code jdbcAuth?}, {@code libpq}, {@code
   *     libpqAuth?}, {@code sqlalchemyPsycopg2}, {@code sqlalchemyPsycopg})
   */
  @SuppressWarnings("PMD.UseConcurrentHashMap")
  public Map<String, String> deriveUrls(SlotCredentials credentials) {

    boolean userPass = credentials != null && credentials.username() != null;
    String user = userPass ? credentials.username() : null;
    String password = userPass ? credentials.password() : null;
    String plainQuery = ConnectionUrls.queryString(queryOf(null, null));
    String path = "/" + ConnectionUrls.encode(database);

    Map<String, String> urls = new LinkedHashMap<>();
    String jdbc = "jdbc:" + scheme() + "://" + ConnectionUrls.hostPort(host(), port()) + path;
    urls.put("jdbc", ConnectionUrls.withQuery(jdbc, plainQuery));
    if (userPass) {
      urls.put(
          "jdbcAuth",
          ConnectionUrls.withQuery(jdbc, ConnectionUrls.queryString(queryOf(user, password))));
    }
    String libpq =
        ConnectionUrls.withQuery(
            scheme() + "://" + ConnectionUrls.hostPort(host(), port()) + path, plainQuery);
    urls.put("libpq", libpq);
    if (userPass) {
      urls.put("libpqAuth", ConnectionUrls.withUserinfo(libpq, user, password));
    }
    urls.put(
        "sqlalchemyPsycopg2",
        ConnectionUrls.withQuery(
            scheme() + "+psycopg2://" + ConnectionUrls.hostPort(host(), port()) + path,
            plainQuery));
    urls.put(
        "sqlalchemyPsycopg",
        ConnectionUrls.withQuery(
            scheme() + "+psycopg://" + ConnectionUrls.hostPort(host(), port()) + path, plainQuery));
    return urls;
  }

  /**
   * The URL query in emission order: the credential pair first (null = omitted — plain keys), then
   * the instance's own parameters, then the slot's {@code options} (search_path pinned in the one
   * form both libpq and pgjdbc accept).
   */
  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private Map<String, String> queryOf(String user, String password) {

    Map<String, String> query = new LinkedHashMap<>();
    if (user != null) {
      query.put("user", user);
      query.put("password", password);
    }
    if (parameters != null) {
      query.putAll(parameters);
    }
    if (searchPath != null) {
      query.put("options", "-c search_path=" + searchPath);
    }
    return query;
  }

  /** Database name the slot connects to. */
  @JsonProperty("database")
  public String database() {
    return database;
  }

  /** The slot's search_path (nullable — see the field javadoc). */
  @JsonProperty("searchPath")
  public String searchPath() {
    return searchPath;
  }

  /** The instance URL's own query parameters (ordered, nullable — see the field javadoc). */
  @JsonProperty("parameters")
  public Map<String, String> parameters() {
    return parameters;
  }

  /** Value semantics over the full field set — see the class javadoc. */
  @Override
  public boolean equals(Object o) {
    return o instanceof PgConnection other
        && Objects.equals(scheme(), other.scheme())
        && Objects.equals(host(), other.host())
        && Objects.equals(port(), other.port())
        && Objects.equals(database, other.database)
        && Objects.equals(searchPath, other.searchPath)
        && Objects.equals(parameters, other.parameters);
  }

  @Override
  public int hashCode() {
    return Objects.hash(scheme(), host(), port(), database, searchPath, parameters);
  }
}
