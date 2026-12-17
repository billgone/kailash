/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.demo;

import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Structured connection for demo slots (category="demo", a {@link ResourceConnection} subclass) —
 * this class is the shape of the slot's top-level {@code connection} field.
 *
 * <p>Class instead of a record: a record cannot extend the abstract base class. No
 * category-specific fields — and the base trio is all {@code null} too: demo is a pure in-memory
 * state machine with no network resource (design §3.1). A distinct class (not a shared "empty" one)
 * is still required: the {@code @JsonTypeName} discriminator is the per-category dispatch key, and
 * {@code SpecModule#connectionType()} must return a class for every category with a driver. The
 * full constructor is the Java-side shape the driver uses at acquire; deserialization goes through
 * the base no-argument constructor + setters.
 *
 * <p>{@link #deriveUrls(SlotCredentials)} returns the empty map — the SPI contract is "never null"
 * ({@code SpecModule#urlsOf}), so a category without any URL returns an empty map, not null.
 *
 * <p>Value semantics (equals/hashCode over the base trio) are this class's responsibility — the
 * base deliberately declares neither (see the base javadoc).
 *
 * @author kailash-sdk
 * @since 1.0
 */
@JsonTypeName("demo")
public class DemoConnection extends ResourceConnection {

  /**
   * Full constructor — the Java-side construction shape the driver uses at acquire (all-null base
   * trio for this category; no category-specific fields).
   */
  public DemoConnection(String scheme, String host, Integer port) {
    super(scheme, host, port);
  }

  /** No-argument constructor — the Jackson deserialization entry (no fields to inject). */
  public DemoConnection() {
    super(null, null, null);
  }

  @Override
  public String category() {
    return "demo";
  }

  /**
   * Derives the category's url key set — computed at the exit, never persisted (see {@code
   * SpecModule#urlsOf}).
   *
   * @param credentials ignored — demo has no network resource and no credentials
   * @return the empty map (the SPI contract is "never null")
   */
  public Map<String, String> deriveUrls(SlotCredentials credentials) {
    return new LinkedHashMap<>();
  }

  /** Value semantics over the full field set (base trio only) — see the class javadoc. */
  @Override
  public boolean equals(Object o) {
    return o instanceof DemoConnection other
        && Objects.equals(scheme(), other.scheme())
        && Objects.equals(host(), other.host())
        && Objects.equals(port(), other.port());
  }

  @Override
  public int hashCode() {
    return Objects.hash(scheme(), host(), port());
  }
}
