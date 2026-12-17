/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.net.MalformedURLException;
import java.net.URI;
import java.util.List;

@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Constraint(validatedBy = ExternalModeConfigured.Validator.class)
public @interface ExternalModeConfigured {

  String message() default
      "kailash.auth.mode=external requires kailash.auth.external.issuer/jwks-url/audience"
          + "/iam-base-url/iam-token/iam-tenant-code";

  Class<?>[] groups() default {};

  Class<? extends Payload>[] payload() default {};

  class Validator implements ConstraintValidator<ExternalModeConfigured, AuthProperties> {

    @Override
    public boolean isValid(AuthProperties props, ConstraintValidatorContext context) {
      if (!"external".equals(props.getMode())) {
        return true;
      }
      boolean valid = true;
      valid &=
          requireKey(
              context,
              "external.issuer",
              props.getExternal().getIssuer(),
              "KAILASH_AUTH_EXTERNAL_ISSUER",
              "JwksVerifier cannot verify tokens without an issuer");
      valid &=
          requireKey(
              context,
              "external.audience",
              props.getExternal().getAudience(),
              "KAILASH_AUTH_EXTERNAL_AUDIENCE",
              "JwksVerifier cannot reject tokens issued for another service without an audience");
      valid &=
          requireKey(
              context,
              "external.jwks-url",
              props.getExternal().getJwksUrl(),
              "KAILASH_AUTH_EXTERNAL_JWKS_URL",
              "JwksVerifier cannot fetch signing keys without a jwks-url");
      valid &=
          requireKey(
              context,
              "external.iam-base-url",
              props.getExternal().getIamBaseUrl(),
              "KAILASH_AUTH_EXTERNAL_IAM_BASE_URL",
              "RemoteUserDirectory needs an address to fetch the user directory (slot backfill / users list)");
      valid &=
          requireKey(
              context,
              "external.iam-token",
              props.getExternal().getIamToken(),
              "KAILASH_AUTH_EXTERNAL_IAM_TOKEN",
              "wxcount-iam is fully JWT-protected; directory requests without service credentials will 401");
      valid &=
          requireKey(
              context,
              "external.iam-tenant-code",
              props.getExternal().getIamTenantCode(),
              "KAILASH_AUTH_EXTERNAL_IAM_TENANT_CODE",
              "M2-P6 directory endpoint is tenant-scoped by path parameter (/api/iam/tenants/{code}/users)");

      valid &= validateWebAuthority(context, props.getExternal().getWebAuthority());
      valid &= validateAgentUsers(context, props.getExternal().getAgentUsers());
      return valid;
    }

    private static boolean validateAgentUsers(
        ConstraintValidatorContext context, List<String> agentUsers) {
      if (agentUsers == null) {
        return true;
      }
      boolean hasViolation = false;
      for (String subject : agentUsers) {
        if (subject != null && !subject.isBlank()) {
          continue;
        }
        context
            .buildConstraintViolationWithTemplate(
                "kailash.auth.external.agent-users (env KAILASH_AUTH_EXTERNAL_AGENT_USERS)"
                    + " must not contain blank subjects")
            .addPropertyNode("external.agent-users")
            .addConstraintViolation();
        hasViolation = true;
      }
      return !hasViolation;
    }

    private static boolean validateWebAuthority(ConstraintValidatorContext context, String value) {
      if (value == null || value.isBlank()) {
        return true;
      }
      if (isHttpUrl(value)) {
        return true;
      }
      context
          .buildConstraintViolationWithTemplate(
              "kailash.auth.external.web-authority (env KAILASH_AUTH_EXTERNAL_WEB_AUTHORITY) "
                  + "is not a valid http(s) URL: "
                  + value
                  + " -- browser-reachable wxcount-iam base URL (same shape as the kailash-web build-time "
                  + "VITE_KAILASH_OIDC_AUTHORITY; a scheme-less localhost:28080 gets rejected the same way)")
          .addPropertyNode("external.web-authority")
          .addConstraintViolation();
      return false;
    }

    private static boolean isHttpUrl(String value) {
      try {
        String protocol = URI.create(value).toURL().getProtocol();
        return "http".equals(protocol) || "https".equals(protocol);
      } catch (IllegalArgumentException | MalformedURLException e) {

        return false;
      }
    }

    private static boolean requireKey(
        ConstraintValidatorContext context,
        String propertyNode,
        String value,
        String envForm,
        String why) {
      if (value != null && !value.isBlank()) {
        return true;
      }
      context
          .buildConstraintViolationWithTemplate(
              "kailash.auth."
                  + propertyNode
                  + " (env "
                  + envForm
                  + ") required when"
                  + " kailash.auth.mode=external — "
                  + why)
          .addPropertyNode(propertyNode)
          .addConstraintViolation();
      return false;
    }
  }
}
