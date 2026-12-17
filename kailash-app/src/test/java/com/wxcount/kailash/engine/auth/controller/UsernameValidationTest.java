/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.controller;

import com.wxcount.kailash.sdk.dto.CreateUserRequest;
import com.wxcount.kailash.sdk.dto.LoginRequest;
import com.wxcount.kailash.sdk.dto.UpdateOwnProfileRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Valid;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.lang.reflect.Method;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class UsernameValidationTest {

  private static ValidatorFactory factory;
  private static Validator validator;

  @BeforeAll
  static void setUp() {
    factory = Validation.buildDefaultValidatorFactory();
    validator = factory.getValidator();
  }

  @AfterAll
  static void tearDown() {
    if (factory != null) {
      factory.close();
    }
  }

  @Test
  void loginRequest_usernameConstraints() {
    assertThat(validator.validate(new LoginRequest("ok.name-1@x", "secret-pass"))).isEmpty();
    assertThat(validator.validate(new LoginRequest("a".repeat(64), "secret-pass"))).isEmpty();

    assertViolation(
        validator.validate(new LoginRequest("a".repeat(65), "secret-pass")),
        "username",
        LoginRequest.USERNAME_MESSAGE);
    assertViolation(
        validator.validate(new LoginRequest("bad\nname", "secret-pass")),
        "username",
        LoginRequest.USERNAME_MESSAGE);
    assertViolation(
        validator.validate(new LoginRequest("bad name", "secret-pass")),
        "username",
        LoginRequest.USERNAME_MESSAGE);
    assertThat(validator.validate(new LoginRequest(null, "secret-pass")))
        .extracting(v -> v.getPropertyPath().toString())
        .contains("username");
  }

  @Test
  void createUserRequest_usernameConstraints() {
    assertThat(
            validator.validate(
                new CreateUserRequest("ok.name-1@x", "Alice", "s3cur3P@ss!", "USER", null, null)))
        .isEmpty();

    assertViolation(
        validator.validate(
            new CreateUserRequest("a".repeat(65), "Alice", "s3cur3P@ss!", "USER", null, null)),
        "username",
        LoginRequest.USERNAME_MESSAGE);
    assertViolation(
        validator.validate(
            new CreateUserRequest("bad\nname", "Alice", "s3cur3P@ss!", "USER", null, null)),
        "username",
        LoginRequest.USERNAME_MESSAGE);
    assertViolation(
        validator.validate(
            new CreateUserRequest("bad name", "Alice", "s3cur3P@ss!", "USER", null, null)),
        "username",
        LoginRequest.USERNAME_MESSAGE);
    assertThat(
            validator.validate(
                new CreateUserRequest(null, "Alice", "s3cur3P@ss!", "USER", null, null)))
        .extracting(v -> v.getPropertyPath().toString())
        .contains("username");
  }

  @Test
  void updateOwnProfileRequest_usernameConstraints() {
    assertThat(validator.validate(new UpdateOwnProfileRequest("ok.name-1@x", "Alice"))).isEmpty();
    assertThat(validator.validate(new UpdateOwnProfileRequest(null, "Alice"))).isEmpty();

    assertViolation(
        validator.validate(new UpdateOwnProfileRequest("a".repeat(65), "Alice")),
        "username",
        LoginRequest.USERNAME_MESSAGE);
    assertViolation(
        validator.validate(new UpdateOwnProfileRequest("bad\nname", "Alice")),
        "username",
        LoginRequest.USERNAME_MESSAGE);
    assertViolation(
        validator.validate(new UpdateOwnProfileRequest("bad name", "Alice")),
        "username",
        LoginRequest.USERNAME_MESSAGE);
  }

  @Test
  void updateOwnProfileEndpoint_hasValidAnnotationOnRequestBody() throws Exception {
    Method method =
        UserController.class.getMethod("updateOwnProfileEndpoint", UpdateOwnProfileRequest.class);
    assertThat(method.getParameters()[0].isAnnotationPresent(Valid.class)).isTrue();
  }

  private static <T> void assertViolation(
      Set<ConstraintViolation<T>> violations, String field, String expectedMessage) {
    assertThat(violations)
        .isNotEmpty()
        .anySatisfy(
            v -> {
              assertThat(v.getPropertyPath().toString()).isEqualTo(field);
              assertThat(v.getMessage()).isEqualTo(expectedMessage);
            });
  }
}
