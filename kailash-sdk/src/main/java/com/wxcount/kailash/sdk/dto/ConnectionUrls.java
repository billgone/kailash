/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The single utility for slot URL assembly, percent-encoding and redaction — plugins provide their
 * keys and formats only and never carry their own encoder (design 2026-11-24 slot-connection
 * redesign §6).
 *
 * <p>Encoding rule: every value is percent-encoded exactly once over the RFC 3986 unreserved set
 * ({@code A-Z a-z 0-9 - . _ ~}); everything else (space, {@code @ & = ? / # % : + ,} ... and all
 * non-ASCII, UTF-8 byte by byte) becomes {@code %XX}. That single conservative set is valid in all
 * three credential/value positions — userinfo, path segment and query value — so one method serves
 * them all; never encode a value that is already encoded (double encoding is the bug this contract
 * exists to kill).
 *
 * <p>Two credential-carrying URL shapes exist and both must round-trip through the same helpers:
 * userinfo ({@code libpqAuth}/{@code mysqlAuth}/{@code amqpAuth}/{@code redisAuth}, via {@link
 * #withUserinfo}) and query {@code user}/{@code password} parameters (PG {@code jdbcAuth} — pgjdbc
 * silently ignores userinfo, design §5, via {@link #queryString}). Redaction handles both shapes in
 * one place ({@link #maskAuthUrl}): the userinfo segment collapses to {@code ***} and query {@code
 * user}/{@code password} values become {@code ***}.
 *
 * <p>Utility class, all static, stateless.
 *
 * @author kailash-sdk
 * @since 1.0
 */
public final class ConnectionUrls {

  private static final String HEX = "0123456789ABCDEF";

  /** RFC 3986 unreserved set; ASCII only — bytes ≥ 0x80 (UTF-8 continuation) always encode. */
  private static final boolean[] UNRESERVED = new boolean[128];

  static {
    for (char c = 'A'; c <= 'Z'; c++) {
      UNRESERVED[c] = true;
    }
    for (char c = 'a'; c <= 'z'; c++) {
      UNRESERVED[c] = true;
    }
    for (char c = '0'; c <= '9'; c++) {
      UNRESERVED[c] = true;
    }
    UNRESERVED['-'] = true;
    UNRESERVED['.'] = true;
    UNRESERVED['_'] = true;
    UNRESERVED['~'] = true;
  }

  private ConnectionUrls() {}

  /**
   * Builds the authority's host:port part — IPv6 hosts (containing {@code :}) get bracketed per RFC
   * 3986 so {@code [::1]:5432} is produced, not the ambiguous {@code ::1:5432}.
   *
   * @param host resource host (nullable — returned as-is)
   * @param port resource port (nullable — the port part is omitted)
   * @return {@code host} / {@code host:port} / {@code [ipv6]:port} (null host yields null)
   */
  public static String hostPort(String host, Integer port) {
    if (host == null) {
      return null;
    }
    String bracketed = host.indexOf(':') >= 0 ? '[' + host + ']' : host;
    return port == null ? bracketed : bracketed + ':' + port;
  }

  /**
   * Percent-encodes a value exactly once over the RFC 3986 unreserved set (see class javadoc).
   *
   * @param value raw value (null/empty pass through unchanged)
   * @return the encoded value, safe for userinfo, path-segment and query-value positions
   */
  public static String encode(String value) {
    if (value == null || value.isEmpty()) {
      return value;
    }
    byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
    StringBuilder sb = new StringBuilder(bytes.length);
    for (byte b : bytes) {
      int c = b & 0xFF;
      if (c < UNRESERVED.length && UNRESERVED[c]) {
        sb.append((char) c);
      } else {
        sb.append('%').append(HEX.charAt(c >>> 4)).append(HEX.charAt(c & 0xF));
      }
    }
    return sb.toString();
  }

  /**
   * Splices a credentials userinfo segment ({@code user[:password]@}) into an absolute URL — the
   * userinfo form of the {@code Auth} keys ({@code libpqAuth}/{@code mysqlAuth}/{@code
   * amqpAuth}/{@code redisAuth}).
   *
   * <p>Both components are encoded here exactly once by {@link #encode}; the {@code :} separator
   * between them is inserted after encoding so a colon inside a password cannot split the segment.
   *
   * @param url absolute URL ({@code scheme://...})
   * @param user username (null = the URL is returned unchanged)
   * @param password password (null = a bare {@code user@} userinfo)
   * @return the URL with {@code user[:password]@} inserted right after {@code scheme://}
   */
  public static String withUserinfo(String url, String user, String password) {
    if (user == null) {
      return url;
    }
    String info = encode(user) + (password == null ? "" : ":" + encode(password));
    int schemeEnd = url.indexOf("://");
    return url.substring(0, schemeEnd + 3) + info + "@" + url.substring(schemeEnd + 3);
  }

  /**
   * Encodes ordered query parameters into a query string — the query form of the {@code Auth} keys
   * (PG {@code jdbcAuth}: {@code user}/{@code password} parameters, because pgjdbc ignores
   * userinfo) and of plain keys ({@code options} ...).
   *
   * <p>Keys and values are raw on input and encoded exactly once by {@link #encode}; iteration
   * order becomes output order — pass an order-preserving map ({@code LinkedHashMap}). A mapping
   * whose value is null is skipped entirely (no {@code k=} residue).
   *
   * @param params ordered key → raw value map (null/empty map yields the empty string)
   * @return {@code k1=v1&k2=v2} with every component encoded once (no leading {@code ?})
   */
  public static String queryString(Map<String, String> params) {
    if (params == null || params.isEmpty()) {
      return "";
    }
    StringBuilder sb = new StringBuilder();
    boolean first = true;
    for (Map.Entry<String, String> entry : params.entrySet()) {
      if (entry.getValue() == null) {
        continue;
      }
      if (!first) {
        sb.append('&');
      }
      first = false;
      sb.append(encode(entry.getKey())).append('=').append(encode(entry.getValue()));
    }
    return sb.toString();
  }

  /**
   * Appends an already-encoded query string (as produced by {@link #queryString}) to a URL.
   *
   * @param url the URL without query
   * @param encodedQuery encoded query string (null/empty = the URL is returned unchanged)
   * @return {@code url?encodedQuery}, or {@code url} as-is
   */
  public static String withQuery(String url, String encodedQuery) {
    if (encodedQuery == null || encodedQuery.isEmpty()) {
      return url;
    }
    return url + '?' + encodedQuery;
  }

  /**
   * Masks one URL of an {@code Auth}-suffixed key: the userinfo segment (between {@code ://} and
   * the authority end) collapses to {@code ***}, and query {@code user}/{@code password} parameter
   * values become {@code ***} — both credential shapes handled in one place (design §7).
   *
   * <p>URLs without credentials (no userinfo, no {@code user}/{@code password} query parameters)
   * pass through byte-for-byte unchanged; an {@code @} inside a query value or fragment never reads
   * as userinfo (the authority is cut off at the first {@code /}, {@code ?} or {@code #}). Only the
   * query before the first {@code #} is masked; the fragment is preserved verbatim.
   *
   * @param url the URL to mask (null/empty pass through unchanged)
   * @return the masked URL
   */
  public static String maskAuthUrl(String url) {
    if (url == null || url.isEmpty()) {
      return url;
    }
    int schemeEnd = url.indexOf("://");
    if (schemeEnd < 0) {
      return url;
    }
    int authorityStart = schemeEnd + 3;
    int authorityEnd = url.length();
    for (int i = authorityStart; i < url.length(); i++) {
      char c = url.charAt(i);
      if (c == '/' || c == '?' || c == '#') {
        authorityEnd = i;
        break;
      }
    }
    String authority = url.substring(authorityStart, authorityEnd);
    int at = authority.lastIndexOf('@');
    String maskedAuthority = at >= 0 ? "***@" + authority.substring(at + 1) : authority;
    return url.substring(0, authorityStart)
        + maskedAuthority
        + maskQuery(url.substring(authorityEnd));
  }

  /**
   * Masks every {@code Auth}-suffixed key's value via {@link #maskAuthUrl} — the shared redaction
   * used by {@code Slot#toString()}/{@code SlotView#toString()} so neither record drifts.
   *
   * @param urls key → URL map (null yields null; null values pass through)
   * @return a new order-preserving map; non-{@code Auth} keys (and their values) untouched
   */
  @SuppressWarnings({"PMD.ReturnEmptyCollectionRatherThanNull", "PMD.UseConcurrentHashMap"})
  public static Map<String, String> maskAuthUrls(Map<String, String> urls) {

    if (urls == null) {
      return null;
    }
    Map<String, String> masked = new LinkedHashMap<>();
    for (Map.Entry<String, String> entry : urls.entrySet()) {
      String value = entry.getValue();
      masked.put(
          entry.getKey(),
          entry.getKey().endsWith("Auth") && value != null ? maskAuthUrl(value) : value);
    }
    return masked;
  }

  /** Masks {@code user}/{@code password} values before the first fragment; the rest verbatim. */
  private static String maskQuery(String pathAndQuery) {
    int fragmentStart = pathAndQuery.indexOf('#');
    String beforeFragment =
        fragmentStart < 0 ? pathAndQuery : pathAndQuery.substring(0, fragmentStart);
    int queryStart = beforeFragment.indexOf('?');
    if (queryStart < 0) {
      return pathAndQuery;
    }
    String fragment = fragmentStart < 0 ? "" : pathAndQuery.substring(fragmentStart);
    String path = beforeFragment.substring(0, queryStart);
    StringBuilder sb = new StringBuilder(path).append('?');
    boolean first = true;
    for (String pair : beforeFragment.substring(queryStart + 1).split("&", -1)) {
      if (!first) {
        sb.append('&');
      }
      first = false;
      int eq = pair.indexOf('=');
      if (eq > 0 && (pair.startsWith("user=") || pair.startsWith("password="))) {
        sb.append(pair, 0, eq).append("=***");
      } else {
        sb.append(pair);
      }
    }
    return sb.append(fragment).toString();
  }
}
