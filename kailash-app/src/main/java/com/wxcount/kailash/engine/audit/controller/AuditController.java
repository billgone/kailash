/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.audit.controller;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.engine.audit.facade.AuditFacade;
import com.wxcount.kailash.engine.audit.service.AuditEventQuery;
import com.wxcount.kailash.engine.config.KailashMetaJson;
import com.wxcount.kailash.sdk.api.AuditApi;
import com.wxcount.kailash.sdk.dto.audit.AuditEventPage;
import com.wxcount.kailash.sdk.dto.audit.AuditEventView;
import com.wxcount.kailash.sdk.dto.audit.AuditStatsResult;
import com.wxcount.kailash.sdk.dto.audit.Granularity;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.ObjectMapper;

@RestController
@RequestMapping("/api")
public class AuditController implements AuditApi {

  private static final int MAX_SIZE = 200;

  private final AuditFacade auditFacade;

  public AuditController(AuditFacade auditFacade) {
    this.auditFacade = auditFacade;
  }

  @Operation(operationId = "auditEvents")
  @GetMapping("/audit/events")

  @SuppressWarnings("PMD.ExcessiveParameterList")
  public AuditEventPage eventsEndpoint(
      @RequestParam(required = false) String slotId,
      @RequestParam(required = false) String callerApp,
      @RequestParam(required = false) String callerRun,
      @RequestParam(required = false) String category,
      @RequestParam(required = false) String operator,
      @RequestParam(required = false) String eventType,
      @RequestParam(required = false) String outcome,
      @RequestParam(required = false) String triggerSource,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
          Instant from,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
          Instant to,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "50") int size,
      @RequestParam(required = false) String sort) {
    auditFacade.validateEventFilters(category, eventType, outcome, triggerSource);
    requirePage(page);
    requireSize(size);
    requireWindow(from, to);
    return auditEvents(
        slotId,
        callerApp,
        callerRun,
        category,
        operator,
        eventType,
        outcome,
        triggerSource,
        from,
        to,
        page,
        size,
        sort);
  }

  @Operation(operationId = "auditSlotHistory")
  @GetMapping("/slots/{slotId}/history")
  public List<AuditEventView> slotHistoryEndpoint(@PathVariable String slotId) {
    return auditSlotHistory(slotId);
  }

  @SuppressWarnings("PMD.ExcessiveParameterList")
  @Override
  public AuditEventPage auditEvents(
      String slotId,
      String callerApp,
      String callerRun,
      String category,
      String operator,
      String eventType,
      String outcome,
      String triggerSource,
      Instant from,
      Instant to,
      int page,
      int size,
      String sort) {
    return auditFacade.auditEvents(
        slotId,
        callerApp,
        callerRun,
        category,
        operator,
        eventType,
        outcome,
        triggerSource,
        from,
        to,
        page,
        size,
        sort);
  }

  @Override
  public List<AuditEventView> auditSlotHistory(String slotId) {
    return auditFacade.auditSlotHistory(slotId);
  }

  @Operation(operationId = "auditStats")
  @GetMapping("/audit/stats")
  public AuditStatsResult statsEndpoint(
      @RequestParam(required = false) String groupBy,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
          Instant from,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
          Instant to,
      @RequestParam(required = false) Granularity granularity) {
    requireStatsGroupBy(groupBy);
    requireWindow(from, to);
    String granularityParam = granularity == null ? null : granularity.name();
    return auditStats(groupBy, from, to, granularityParam);
  }

  @Override
  public AuditStatsResult auditStats(String groupBy, Instant from, Instant to, String granularity) {
    return auditFacade.auditStats(groupBy, from, to, granularity);
  }

  @Override
  public long auditPurge(Instant before) {
    return auditFacade.auditPurge(before);
  }

  @Override
  public InputStream auditEventsExport(
      String slotId,
      String callerApp,
      String callerRun,
      String category,
      String operator,
      String eventType,
      String outcome,
      String triggerSource,
      Instant from,
      Instant to) {
    return auditFacade.auditEventsExport(
        slotId,
        callerApp,
        callerRun,
        category,
        operator,
        eventType,
        outcome,
        triggerSource,
        from,
        to);
  }

  @Operation(operationId = "auditPurge")
  @DeleteMapping("/audit/events")
  public long purgeEndpoint(
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
          Instant before) {
    if (before == null) {
      throw new BadRequestException(KailashErrorCode.INVALID_ARGUMENT, "before is required");
    }
    return auditPurge(before);
  }

  @Operation(
      operationId = "auditEventsExport",
      responses =
          @ApiResponse(
              responseCode = "200",
              description = "NDJSON audit event export (one event per line, occurredAt asc)",
              content =
                  @Content(
                      mediaType = "application/x-ndjson",
                      schema = @Schema(type = "string", format = "byte"))))
  @GetMapping("/audit/events/export")

  @SuppressWarnings("PMD.ExcessiveParameterList")
  public void exportEndpoint(
      @RequestParam(required = false) String slotId,
      @RequestParam(required = false) String callerApp,
      @RequestParam(required = false) String callerRun,
      @RequestParam(required = false) String category,
      @RequestParam(required = false) String operator,
      @RequestParam(required = false) String eventType,
      @RequestParam(required = false) String outcome,
      @RequestParam(required = false) String triggerSource,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
          Instant from,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
          Instant to,
      HttpServletResponse response)
      throws IOException {
    auditFacade.validateEventFilters(category, eventType, outcome, triggerSource);
    requireWindow(from, to);
    AuditEventQuery filter =
        new AuditEventQuery(
            slotId,
            callerApp,
            callerRun,
            category,
            operator,
            eventType,
            outcome,
            triggerSource,
            from,
            to,
            0,
            0,
            null);
    response.setContentType("application/x-ndjson");
    ObjectMapper mapper = KailashMetaJson.mapper();

    auditFacade.exportEach(
        filter,
        view -> {
          response.getWriter().write(mapper.writeValueAsString(view));
          response.getWriter().write("\n");
          response.getWriter().flush();
        });
  }

  private static void requirePage(int page) {
    if (page < 0) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT, "page must be >= 0, got: " + page);
    }
  }

  private static void requireSize(int size) {
    if (size < 1 || size > MAX_SIZE) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "size must be between 1 and " + MAX_SIZE + ", got: " + size);
    }
  }

  private static void requireStatsGroupBy(String groupBy) {
    if (groupBy == null || groupBy.isBlank()) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "groupBy must be one of category, callerApp, callerRun, operator, tenantId, agentId");
    }
    if (!List.of("category", "callerApp", "callerRun", "operator", "tenantId", "agentId")
        .contains(groupBy)) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "groupBy must be one of category, callerApp, callerRun, operator, tenantId, agentId, got: "
              + groupBy);
    }
  }

  private static void requireWindow(Instant from, Instant to) {
    if (from != null && to != null && from.isAfter(to)) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT, "from must not be after to: " + from + " > " + to);
    }
  }
}
