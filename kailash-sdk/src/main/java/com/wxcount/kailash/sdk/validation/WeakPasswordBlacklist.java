/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.validation;

import java.util.Locale;
import java.util.Set;

/**
 * Common weak password blacklist (top-100, embedded constants) — the password policy's "must not be
 * a ubiquitous password" criterion.
 *
 * <p><b>List source</b>: copied verbatim from SecLists {@code
 * Passwords/Common-Credentials/xato-net-10-million-passwords-100.txt} (Daniel Miessler's SecLists;
 * the frequency top-100 of xato's ten-million-password corpus, a widely used security-community
 * reference list) — entries under 8 characters ({@code 123456} and friends) are kept untrimmed: the
 * list stays verifiably identical to the upstream file, short passwords are intercepted first by
 * the DTO's {@code @Size(min = 8)}, and the blacklist only catches the "long enough yet ubiquitous"
 * ones ({@code password} / {@code qwertyuiop} / {@code 12345678} …). The upstream file has 100
 * lines, exactly 1 of them blank; the 99 non-empty entries are copied verbatim (reconciled line by
 * line against the upstream on 2026-09-14).
 *
 * <p><b>Matching semantics</b>: case-insensitive ({@code Password} is as weak as {@code password})
 * — both sides are lowercased with {@link Locale#ROOT} before comparison; no trimming
 * (leading/trailing whitespace is itself password content, and {@code @Size} counts the original
 * length).
 *
 * @author kailash-sdk
 * @since 1.0
 */
public final class WeakPasswordBlacklist {

  /**
   * The top-100 weak passwords (the upstream file is already all lowercase; matching also
   * lowercases before comparison).
   */
  private static final Set<String> TOP_100 =
      Set.of(
          "123456",
          "password",
          "12345678",
          "qwerty",
          "123456789",
          "12345",
          "1234",
          "111111",
          "1234567",
          "dragon",
          "123123",
          "baseball",
          "abc123",
          "football",
          "monkey",
          "letmein",
          "696969",
          "shadow",
          "master",
          "666666",
          "qwertyuiop",
          "123321",
          "mustang",
          "1234567890",
          "michael",
          "654321",
          "pussy",
          "superman",
          "1qaz2wsx",
          "7777777",
          "fuckyou",
          "121212",
          "000000",
          "qazwsx",
          "123qwe",
          "killer",
          "trustno1",
          "jordan",
          "jennifer",
          "zxcvbnm",
          "asdfgh",
          "hunter",
          "buster",
          "soccer",
          "harley",
          "batman",
          "andrew",
          "tigger",
          "sunshine",
          "iloveyou",
          "fuckme",
          "2000",
          "charlie",
          "robert",
          "thomas",
          "hockey",
          "ranger",
          "daniel",
          "starwars",
          "klaster",
          "112233",
          "george",
          "asshole",
          "computer",
          "michelle",
          "jessica",
          "pepper",
          "1111",
          "zxcvbn",
          "555555",
          "11111111",
          "131313",
          "freedom",
          "777777",
          "pass",
          "fuck",
          "maggie",
          "159753",
          "aaaaaa",
          "ginger",
          "princess",
          "joshua",
          "cheese",
          "amanda",
          "summer",
          "love",
          "ashley",
          "6969",
          "nicole",
          "chelsea",
          "biteme",
          "matthew",
          "access",
          "yankees",
          "987654321",
          "dallas",
          "austin",
          "thunder",
          "taylor");

  private WeakPasswordBlacklist() {}

  /**
   * Decides whether the password hits the blacklist (case-insensitive).
   *
   * @param password the plaintext password ({@code null} is left to {@code @NotBlank} to catch;
   *     treated here as not a hit)
   * @return true = weak password (reject)
   */
  public static boolean isWeak(String password) {
    return password != null && TOP_100.contains(password.toLowerCase(Locale.ROOT));
  }
}
