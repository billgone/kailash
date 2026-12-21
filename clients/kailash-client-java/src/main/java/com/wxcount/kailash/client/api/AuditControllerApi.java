/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: MIT
 */
package com.wxcount.kailash.client.api;

import com.wxcount.common.rest.ApiClient;
import com.wxcount.kailash.client.KailashClient;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import tools.jackson.core.type.TypeReference;

@SuppressWarnings("PMD.ExcessiveParameterList")
public class AuditControllerApi implements com.wxcount.kailash.sdk.api.AuditApi {

  private final ApiClient apiClient;

  public AuditControllerApi(KailashClient client) {
    this(client.apiClient());
  }

  public AuditControllerApi(ApiClient apiClient) {
    this.apiClient = apiClient;
  }

  @SuppressWarnings({"PMD.NPathComplexity", "PMD.ConsecutiveAppendsShouldReuse"})
  @Override
  public com.wxcount.kailash.sdk.dto.audit.AuditEventPage auditEvents(
      String slotId,
      String callerApp,
      String callerRun,
      String category,
      String operator,
      String eventType,
      String outcome,
      String triggerSource,
      java.time.Instant from,
      java.time.Instant to,
      int page,
      int size,
      String sort) {
    String path = "/api/audit/events";

    StringBuilder queryBuilder = new StringBuilder(256);
    if (slotId != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?slotId=" : "&slotId=")
          .append(
              URLEncoder.encode(String.valueOf(slotId), StandardCharsets.UTF_8)
                  .replace("+", "%20"));
    }
    if (callerApp != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?callerApp=" : "&callerApp=")
          .append(
              URLEncoder.encode(String.valueOf(callerApp), StandardCharsets.UTF_8)
                  .replace("+", "%20"));
    }
    if (callerRun != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?callerRun=" : "&callerRun=")
          .append(
              URLEncoder.encode(String.valueOf(callerRun), StandardCharsets.UTF_8)
                  .replace("+", "%20"));
    }
    if (category != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?category=" : "&category=")
          .append(
              URLEncoder.encode(String.valueOf(category), StandardCharsets.UTF_8)
                  .replace("+", "%20"));
    }
    if (operator != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?operator=" : "&operator=")
          .append(
              URLEncoder.encode(String.valueOf(operator), StandardCharsets.UTF_8)
                  .replace("+", "%20"));
    }
    if (eventType != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?eventType=" : "&eventType=")
          .append(
              URLEncoder.encode(String.valueOf(eventType), StandardCharsets.UTF_8)
                  .replace("+", "%20"));
    }
    if (outcome != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?outcome=" : "&outcome=")
          .append(
              URLEncoder.encode(String.valueOf(outcome), StandardCharsets.UTF_8)
                  .replace("+", "%20"));
    }
    if (triggerSource != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?triggerSource=" : "&triggerSource=")
          .append(
              URLEncoder.encode(String.valueOf(triggerSource), StandardCharsets.UTF_8)
                  .replace("+", "%20"));
    }
    if (from != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?from=" : "&from=")
          .append(
              URLEncoder.encode(String.valueOf(from), StandardCharsets.UTF_8).replace("+", "%20"));
    }
    if (to != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?to=" : "&to=")
          .append(
              URLEncoder.encode(String.valueOf(to), StandardCharsets.UTF_8).replace("+", "%20"));
    }
    queryBuilder
        .append(queryBuilder.length() == 0 ? "?page=" : "&page=")
        .append(
            URLEncoder.encode(String.valueOf(page), StandardCharsets.UTF_8).replace("+", "%20"));
    queryBuilder
        .append(queryBuilder.length() == 0 ? "?size=" : "&size=")
        .append(
            URLEncoder.encode(String.valueOf(size), StandardCharsets.UTF_8).replace("+", "%20"));
    if (sort != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?sort=" : "&sort=")
          .append(
              URLEncoder.encode(String.valueOf(sort), StandardCharsets.UTF_8).replace("+", "%20"));
    }
    if (queryBuilder.length() > 0) {
      path = path + queryBuilder;
    }
    return apiClient.exchange().get(path, com.wxcount.kailash.sdk.dto.audit.AuditEventPage.class);
  }

  @SuppressWarnings({"PMD.NPathComplexity", "PMD.ConsecutiveAppendsShouldReuse"})
  @Override
  public java.io.InputStream auditEventsExport(
      String slotId,
      String callerApp,
      String callerRun,
      String category,
      String operator,
      String eventType,
      String outcome,
      String triggerSource,
      java.time.Instant from,
      java.time.Instant to) {
    String path = "/api/audit/events/export";

    StringBuilder queryBuilder = new StringBuilder(256);
    if (slotId != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?slotId=" : "&slotId=")
          .append(
              URLEncoder.encode(String.valueOf(slotId), StandardCharsets.UTF_8)
                  .replace("+", "%20"));
    }
    if (callerApp != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?callerApp=" : "&callerApp=")
          .append(
              URLEncoder.encode(String.valueOf(callerApp), StandardCharsets.UTF_8)
                  .replace("+", "%20"));
    }
    if (callerRun != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?callerRun=" : "&callerRun=")
          .append(
              URLEncoder.encode(String.valueOf(callerRun), StandardCharsets.UTF_8)
                  .replace("+", "%20"));
    }
    if (category != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?category=" : "&category=")
          .append(
              URLEncoder.encode(String.valueOf(category), StandardCharsets.UTF_8)
                  .replace("+", "%20"));
    }
    if (operator != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?operator=" : "&operator=")
          .append(
              URLEncoder.encode(String.valueOf(operator), StandardCharsets.UTF_8)
                  .replace("+", "%20"));
    }
    if (eventType != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?eventType=" : "&eventType=")
          .append(
              URLEncoder.encode(String.valueOf(eventType), StandardCharsets.UTF_8)
                  .replace("+", "%20"));
    }
    if (outcome != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?outcome=" : "&outcome=")
          .append(
              URLEncoder.encode(String.valueOf(outcome), StandardCharsets.UTF_8)
                  .replace("+", "%20"));
    }
    if (triggerSource != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?triggerSource=" : "&triggerSource=")
          .append(
              URLEncoder.encode(String.valueOf(triggerSource), StandardCharsets.UTF_8)
                  .replace("+", "%20"));
    }
    if (from != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?from=" : "&from=")
          .append(
              URLEncoder.encode(String.valueOf(from), StandardCharsets.UTF_8).replace("+", "%20"));
    }
    if (to != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?to=" : "&to=")
          .append(
              URLEncoder.encode(String.valueOf(to), StandardCharsets.UTF_8).replace("+", "%20"));
    }
    if (queryBuilder.length() > 0) {
      path = path + queryBuilder;
    }

    return apiClient.exchange().getStream(path);
  }

  @SuppressWarnings({"PMD.NPathComplexity", "PMD.ConsecutiveAppendsShouldReuse"})
  @Override
  public long auditPurge(java.time.Instant before) {
    String path = "/api/audit/events";

    StringBuilder queryBuilder = new StringBuilder(256);
    if (before != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?before=" : "&before=")
          .append(
              URLEncoder.encode(String.valueOf(before), StandardCharsets.UTF_8)
                  .replace("+", "%20"));
    }
    if (queryBuilder.length() > 0) {
      path = path + queryBuilder;
    }

    Long boxed = apiClient.exchange().delete(path, Long.class);
    return boxed == null ? 0L : boxed;
  }

  @Override

  @SuppressWarnings("PMD.UseDiamondOperator")
  public List<com.wxcount.kailash.sdk.dto.audit.AuditEventView> auditSlotHistory(String slotId) {
    String path =
        "/api/slots/{slotId}/history".replace("{" + "slotId" + "}", String.valueOf(slotId));

    return apiClient
        .exchange()
        .get(path, new TypeReference<List<com.wxcount.kailash.sdk.dto.audit.AuditEventView>>() {});
  }

  @SuppressWarnings({"PMD.NPathComplexity", "PMD.ConsecutiveAppendsShouldReuse"})
  @Override
  public com.wxcount.kailash.sdk.dto.audit.AuditStatsResult auditStats(
      String groupBy, java.time.Instant from, java.time.Instant to, String granularity) {
    String path = "/api/audit/stats";

    StringBuilder queryBuilder = new StringBuilder(256);
    if (groupBy != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?groupBy=" : "&groupBy=")
          .append(
              URLEncoder.encode(String.valueOf(groupBy), StandardCharsets.UTF_8)
                  .replace("+", "%20"));
    }
    if (from != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?from=" : "&from=")
          .append(
              URLEncoder.encode(String.valueOf(from), StandardCharsets.UTF_8).replace("+", "%20"));
    }
    if (to != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?to=" : "&to=")
          .append(
              URLEncoder.encode(String.valueOf(to), StandardCharsets.UTF_8).replace("+", "%20"));
    }
    if (granularity != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?granularity=" : "&granularity=")
          .append(
              URLEncoder.encode(String.valueOf(granularity), StandardCharsets.UTF_8)
                  .replace("+", "%20"));
    }
    if (queryBuilder.length() > 0) {
      path = path + queryBuilder;
    }
    return apiClient.exchange().get(path, com.wxcount.kailash.sdk.dto.audit.AuditStatsResult.class);
  }
}
