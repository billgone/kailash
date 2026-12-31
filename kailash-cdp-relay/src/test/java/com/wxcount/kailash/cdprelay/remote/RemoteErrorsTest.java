/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.remote;

import com.wxcount.common.error.ErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.BaseException;
import com.wxcount.common.exception.BusinessException;
import com.wxcount.common.exception.ConflictException;
import com.wxcount.common.exception.ForbiddenException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.common.exception.ServiceUnavailableException;
import com.wxcount.common.exception.UnauthorizedException;
import com.wxcount.kailash.sdk.error.AuthErrorCode;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.slot.CredentialGroupInProgressException;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

class RemoteErrorsTest {

  static Stream<Arguments> exceptionMappings() {
    return Stream.of(
        Arguments.of(401, UnauthorizedException.class, AuthErrorCode.UNAUTHENTICATED),
        Arguments.of(403, ForbiddenException.class, AuthErrorCode.FORBIDDEN),
        Arguments.of(404, NotFoundException.class, SlotErrorCode.SLOT_NOT_FOUND),
        Arguments.of(409, ConflictException.class, SlotErrorCode.SLOT_STATE_CONFLICT),
        Arguments.of(410, BusinessException.class, SlotErrorCode.SLOT_TTL_EXPIRED),
        Arguments.of(500, ServiceUnavailableException.class, KailashErrorCode.SERVICE_UNAVAILABLE),
        Arguments.of(503, ServiceUnavailableException.class, KailashErrorCode.SERVICE_UNAVAILABLE));
  }

  @ParameterizedTest(name = "HTTP {0} rebuilt as {1}")
  @MethodSource("exceptionMappings")
  void toExceptionMapsStatusAndPreservesMessage(
      int httpStatus, Class<? extends BaseException> expectedType, ErrorCode expectedCode) {
    BaseException exception =
        RemoteErrors.toException(httpStatus, "remote.error.key", "remote failure");

    assertThat(exception).isInstanceOf(expectedType).hasMessage("remote failure");
    assertThat(exception.getErrorCode()).isEqualTo(expectedCode);
  }

  @Test
  void fromExceptionExtractsBusinessExceptionPayload() {
    RemoteErrors.ErrorPayload payload =
        RemoteErrors.fromException(
            new BusinessException(SlotErrorCode.SLOT_TTL_EXPIRED, "slot expired"));

    assertThat(payload.httpStatus()).isEqualTo(410);
    assertThat(payload.messageKey()).isEqualTo("kailash.slot.ttl_expired");
    assertThat(payload.message()).isEqualTo("slot expired");
  }

  @Test
  void fromExceptionExtractsParameterizedArgs() {
    RemoteErrors.ErrorPayload payload =
        RemoteErrors.fromException(
            new BadRequestException(KailashErrorCode.INVALID_ARGUMENT, new Object[] {"chrome"}));

    assertThat(payload.httpStatus()).isEqualTo(400);
    assertThat(payload.messageKey()).isEqualTo("kailash.invalid_argument");
    assertThat(payload.args()).containsExactly("chrome");
  }

  @Test
  void fromExceptionDescribesUnexpectedThrowable() {
    RemoteErrors.ErrorPayload payload =
        RemoteErrors.fromException(new RuntimeException("unexpected failure"));

    assertThat(payload.httpStatus()).isEqualTo(500);
    assertThat(payload.messageKey()).isEqualTo("java.lang.RuntimeException");
    assertThat(payload.message()).isEqualTo("unexpected failure");

    assertThat(payload.args()).isNull();
  }

  @Test
  void fromExceptionMarksOnlyCredentialGroupInProgress() {
    RemoteErrors.ErrorPayload marked =
        RemoteErrors.fromException(new CredentialGroupInProgressException(17L, "slot-1"));
    RemoteErrors.ErrorPayload ordinary =
        RemoteErrors.fromException(
            new ConflictException(SlotErrorCode.SLOT_TRANSITIONAL, "ordinary conflict"));

    assertThat(marked.credentialGroupInProgress()).isTrue();
    assertThat(ordinary.credentialGroupInProgress()).isNull();
    JsonMapper mapper = JsonMapper.builder().build();
    JsonNode markedJson = mapper.readTree(mapper.writeValueAsString(marked));
    JsonNode ordinaryJson = mapper.readTree(mapper.writeValueAsString(ordinary));
    assertThat(markedJson.get("credentialGroupInProgress").asBoolean()).isTrue();
    assertThat(ordinaryJson.has("credentialGroupInProgress")).isFalse();
  }

  @Test
  void errorPayloadSerializationOmitsNullArgsAndWritesPresentArgs() {
    JsonMapper mapper = JsonMapper.builder().build();

    RemoteErrors.ErrorPayload withArgs =
        RemoteErrors.fromException(
            new BadRequestException(KailashErrorCode.INVALID_ARGUMENT, new Object[] {"chrome"}));
    JsonNode withArgsNode = mapper.readTree(mapper.writeValueAsString(withArgs));
    assertThat(withArgsNode.get("args").isArray()).isTrue();
    assertThat(withArgsNode.get("args").get(0).asString()).isEqualTo("chrome");

    RemoteErrors.ErrorPayload withoutArgs =
        RemoteErrors.fromException(new BusinessException(SlotErrorCode.SLOT_TTL_EXPIRED, "gone"));
    JsonNode withoutArgsNode = mapper.readTree(mapper.writeValueAsString(withoutArgs));
    assertThat(withoutArgsNode.has("args")).as("args 为 null 时 JSON 省略该字段").isFalse();
  }
}
