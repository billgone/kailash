/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.spi;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EndpointShapeValidatorTest {

  private static final String CATEGORY = "minio";
  private static final String INSTANCE_NAME = "minio-1";

  @ParameterizedTest
  @ValueSource(strings = {"http://host:9000", "https://host:443", "http://host:9000/"})
  void bareHttpEndpoint_isAccepted(String endpoint) {
    assertThatCode(
            () -> EndpointShapeValidator.requireBareHttpUrl(endpoint, CATEGORY, INSTANCE_NAME))
        .doesNotThrowAnyException();
  }

  @ParameterizedTest
  @MethodSource("invalidEndpoints")
  void invalidEndpoint_isRejectedWithBadRequest(String endpoint, String reason, String hint) {
    assertThatThrownBy(
            () -> EndpointShapeValidator.requireBareHttpUrl(endpoint, CATEGORY, INSTANCE_NAME))
        .isInstanceOf(BadRequestException.class)
        .hasMessage(expectedMessage(reason, hint, endpoint))
        .extracting(e -> ((BadRequestException) e).getErrorCode())
        .isEqualTo(KailashErrorCode.INVALID_ARGUMENT);
  }

  @Test
  void malformedEndpoint_preservesUriParsingCause() {
    assertThatThrownBy(
            () ->
                EndpointShapeValidator.requireBareHttpUrl(
                    "http://host:9000/%zz", CATEGORY, INSTANCE_NAME))
        .isInstanceOf(BadRequestException.class)
        .hasCauseInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("malformed");
  }

  private static String expectedMessage(String reason, String hint, String endpoint) {
    return CATEGORY
        + " endpoint must be bare http(s) URL ("
        + reason
        + ": "
        + hint
        + "), instance="
        + INSTANCE_NAME
        + ", got="
        + endpoint;
  }

  private static Stream<Arguments> invalidEndpoints() {
    return Stream.of(

        Arguments.of("host:9000", "scheme", "must be lowercase http or https"),
        Arguments.of("ftp://host:9000", "scheme", "must be lowercase http or https"),
        Arguments.of("HTTPS://host/", "scheme", "must be lowercase http or https"),

        Arguments.of("https://host", "port", "explicit port 1-65535 required"),
        Arguments.of("http://host:0", "port", "explicit port 1-65535 required"),
        Arguments.of("http://host:65536", "port", "explicit port 1-65535 required"),
        Arguments.of("http://host:99999", "port", "explicit port 1-65535 required"),

        Arguments.of("http://root:secret@host:9000", "userinfo", "not allowed"),

        Arguments.of("http://host:9000/minio-tenant", "path", "no path allowed"),
        Arguments.of("http://host:9000//", "path", "no path allowed"),
        Arguments.of("http://host:9000/path/", "path", "no path allowed"),
        Arguments.of(
            "https://host:9000/" + "very-long-tenant-prefix/".repeat(8), "path", "no path allowed"),

        Arguments.of("http://host:9000?bucket=logs", "query", "no query allowed"),
        Arguments.of("http://host:9000?", "query", "no query allowed"),
        Arguments.of("http://host:9000/?", "query", "no query allowed"),
        Arguments.of("http://host:9000#fragment", "fragment", "no fragment allowed"),
        Arguments.of("http://host:9000#", "fragment", "no fragment allowed"),
        Arguments.of("http://host:9000/#", "fragment", "no fragment allowed"),

        Arguments.of("http://host:9000/%zz", "malformed", "invalid URL"),
        Arguments.of("http:///", "host", "missing host"),
        Arguments.of(null, "blank", "empty"),
        Arguments.of("", "blank", "empty"),
        Arguments.of("   ", "blank", "empty"));
  }
}
