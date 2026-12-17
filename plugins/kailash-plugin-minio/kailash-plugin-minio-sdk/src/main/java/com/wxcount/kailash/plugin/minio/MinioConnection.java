/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.minio;

import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.ConnectionUrls;
import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Structured connection for MinIO slots (category="minio", a {@link ResourceConnection} subclass) —
 * this class is the shape of the slot's top-level {@code connection} field.
 *
 * <p>Class instead of a record: a record cannot extend the abstract base class. No
 * category-specific fields — the bucket name is the slot's {@code resourceName} (a top-level slot
 * field, not part of the connection), so the base trio (scheme/host/port) is the whole shape. The
 * full constructor is the Java-side shape the driver uses at acquire; deserialization goes through
 * the base no-argument constructor + setters.
 *
 * <p>{@link #deriveUrls(SlotCredentials)} produces the category's url key set (design 2026-11-24
 * slot-connection redesign §3.3): the single {@code http} key (scheme://host:port). Deliberately
 * <b>no</b> credential-carrying key (design §10): the AK/SK go through the AWS SDK's credential
 * provider, not the URL — the credentials argument is ignored entirely here. Clients must also set
 * path-style addressing ({@code forcePathStyle: true}) or the SDK folds the bucket into the
 * hostname (design §8) — that switch is a client option, not a connection field.
 *
 * <p>Value semantics (equals/hashCode over the full field set) are this class's responsibility —
 * the base deliberately declares neither (see the base javadoc). No credential ever enters an
 * instance of this class, so the default {@code toString()} is safe.
 *
 * @author kailash-sdk
 * @since 1.0
 */
@JsonTypeName("minio")
public class MinioConnection extends ResourceConnection {

  /**
   * Full constructor — the Java-side construction shape the driver uses at acquire (base fields via
   * super).
   */
  public MinioConnection(String scheme, String host, Integer port) {
    super(scheme, host, port);
  }

  @Override
  public String category() {
    return "minio";
  }

  /**
   * Derives the category's url key set — computed at the exit, never persisted (see {@code
   * SpecModule#urlsOf}).
   *
   * @param credentials ignored — this category has no credential-carrying URL key (design §10)
   * @return ordered key → URL map (the single {@code http} key)
   */
  @SuppressWarnings("PMD.UseConcurrentHashMap")
  public Map<String, String> deriveUrls(SlotCredentials credentials) {

    Map<String, String> urls = new LinkedHashMap<>();
    urls.put("http", scheme() + "://" + ConnectionUrls.hostPort(host(), port()));
    return urls;
  }

  /** Value semantics over the full field set (base trio only) — see the class javadoc. */
  @Override
  public boolean equals(Object o) {
    return o instanceof MinioConnection other
        && Objects.equals(scheme(), other.scheme())
        && Objects.equals(host(), other.host())
        && Objects.equals(port(), other.port());
  }

  @Override
  public int hashCode() {
    return Objects.hash(scheme(), host(), port());
  }
}
