/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.audit.service;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.engine.audit.repository.AuditEventEntity;
import com.wxcount.kailash.engine.audit.repository.AuditEventRepository;
import com.wxcount.kailash.engine.config.KailashMetaJson;
import com.wxcount.kailash.sdk.audit.AuditEventType;
import com.wxcount.kailash.sdk.audit.TriggerSource;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.dto.audit.AuditEventPage;
import com.wxcount.kailash.sdk.dto.audit.AuditEventView;
import com.wxcount.kailash.sdk.dto.audit.AuditStatsBucket;
import com.wxcount.kailash.sdk.dto.audit.AuditStatsGroup;
import com.wxcount.kailash.sdk.dto.audit.AuditStatsResult;
import com.wxcount.kailash.sdk.dto.audit.Granularity;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Sort.Direction;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;

@Service
@Slf4j

@SuppressWarnings("PMD.CouplingBetweenObjects")
public class AuditQueryService {

  private static final Duration MIN_RETENTION = Duration.ofHours(24);

  public static final int STATS_MAX_ROWS = 50_000;

  public static final Duration STATS_DEFAULT_WINDOW = Duration.ofDays(30);

  public static final Set<String> SORT_FIELDS =
      Set.of(
          "occurredAt",
          "slotId",
          "category",
          "callerApp",
          "callerRun",
          "operator",
          "eventType",
          "outcome",
          "triggerSource",
          "durationMs",
          "slotLifetimeMs");

  private static final String DEFAULT_SORT = "occurredAt,desc";

  private final AuditEventRepository repository;
  private final AuditService auditService;

  public AuditQueryService(AuditEventRepository repository, AuditService auditService) {
    this.repository = repository;
    this.auditService = auditService;
  }

  public AuditEventPage events(AuditEventQuery query) {
    ParsedSort parsed = parseSort(query.sort() == null ? DEFAULT_SORT : query.sort());
    List<String> categories = parseCsvFilter(query.category(), "category");
    List<String> eventTypes =
        requireEnumValues(query.eventType(), AuditEventType.class, "eventType");
    List<String> outcomes = requireOutcomes(query.outcome());
    List<String> triggerSources =
        requireEnumValues(query.triggerSource(), TriggerSource.class, "triggerSource");
    int page = query.page();
    int size = query.size();
    Specification<AuditEventEntity> spec =
        (root, cq, cb) -> {
          List<Predicate> where = new ArrayList<>();
          if (query.slotId() != null) {
            where.add(cb.equal(root.get("slotId"), query.slotId()));
          }
          if (query.callerApp() != null) {
            where.add(cb.equal(root.get("callerApp"), query.callerApp()));
          }
          if (query.callerRun() != null) {
            where.add(cb.equal(root.get("callerRun"), query.callerRun()));
          }
          addMultiValuePredicate(where, root, cb, "category", categories);
          if (query.operator() != null) {
            where.add(cb.equal(root.get("operator"), query.operator()));
          }
          addMultiValuePredicate(where, root, cb, "eventType", eventTypes);
          addMultiValuePredicate(where, root, cb, "outcome", outcomes);
          addMultiValuePredicate(where, root, cb, "triggerSource", triggerSources);
          if (query.from() != null) {
            where.add(cb.greaterThanOrEqualTo(root.get("occurredAt"), query.from()));
          }
          if (query.to() != null) {
            where.add(cb.lessThanOrEqualTo(root.get("occurredAt"), query.to()));
          }
          return cb.and(where.toArray(Predicate[]::new));
        };
    Direction direction = parsed.asc() ? Direction.ASC : Direction.DESC;
    Pageable pageable =
        PageRequest.of(
            page, size, Sort.by(direction, parsed.field()).and(Sort.by(direction, "id")));
    Page<AuditEventView> result = repository.findAll(spec, pageable).map(AuditQueryService::toView);
    if (log.isDebugEnabled()) {
      log.debug(
          "[audit-query] events total={} items={} page={} size={} sort={}",
          result.getTotalElements(),
          result.getNumberOfElements(),
          page,
          size,
          parsed.field() + "," + (parsed.asc() ? "asc" : "desc"));
    }
    return new AuditEventPage(
        result.getContent(), result.getNumber(), result.getSize(), result.getTotalElements());
  }

  public static List<String> parseCsvFilter(String raw, String paramName) {
    if (raw == null) {
      return List.of();
    }
    String[] parts = raw.split(",", -1);
    List<String> values = new ArrayList<>(parts.length);
    for (String part : parts) {
      String trimmed = part.trim();
      if (trimmed.isEmpty()) {
        throw new BadRequestException(
            KailashErrorCode.INVALID_ARGUMENT,
            paramName + " must not contain empty values, got: " + raw);
      }
      values.add(trimmed);
    }
    return List.copyOf(values);
  }

  public static <E extends Enum<E>> List<String> requireEnumValues(
      String raw, Class<E> type, String paramName) {
    List<String> values = parseCsvFilter(raw, paramName);
    for (String token : values) {
      try {
        Enum.valueOf(type, token);
      } catch (IllegalArgumentException e) {
        throw new BadRequestException(
            KailashErrorCode.INVALID_ARGUMENT,
            paramName
                + " must be one of "
                + Arrays.toString(type.getEnumConstants())
                + ", got: "
                + token,
            e);
      }
    }
    return values;
  }

  public static List<String> requireOutcomes(String raw) {
    List<String> values = parseCsvFilter(raw, "outcome");
    for (String token : values) {
      if (!AuditEventRecord.OUTCOME_SUCCESS.equals(token)
          && !AuditEventRecord.OUTCOME_FAILURE.equals(token)) {
        throw new BadRequestException(
            KailashErrorCode.INVALID_ARGUMENT, "outcome must be SUCCESS or FAILURE, got: " + token);
      }
    }
    return values;
  }

  private static void addMultiValuePredicate(
      List<Predicate> where,
      Root<AuditEventEntity> root,
      CriteriaBuilder cb,
      String field,
      List<String> values) {
    if (values.isEmpty()) {
      return;
    }
    if (values.size() == 1) {
      where.add(cb.equal(root.get(field), values.get(0)));
    } else {
      where.add(root.get(field).in(values));
    }
  }

  public AuditStatsResult stats(AuditStatsQuery query) {
    Instant now = Instant.now();
    Instant effectiveTo = query.to() != null ? query.to() : now;
    Instant effectiveFrom =
        query.from() != null ? query.from() : effectiveTo.minus(STATS_DEFAULT_WINDOW);
    if (effectiveFrom.isAfter(effectiveTo)) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "audit stats window inverted: from " + effectiveFrom + " is after to " + effectiveTo);
    }

    Specification<AuditEventEntity> spec =
        (root, cq, cb) ->
            cb.and(
                cb.greaterThanOrEqualTo(root.get("occurredAt"), effectiveFrom),
                cb.lessThanOrEqualTo(root.get("occurredAt"), effectiveTo));

    List<AuditEventEntity> events =
        repository.findAll(spec, PageRequest.of(0, STATS_MAX_ROWS + 1)).getContent();
    if (events.size() > STATS_MAX_ROWS) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "audit stats window too broad (fetched >50000 rows), narrow from/to");
    }
    if (log.isDebugEnabled()) {
      log.debug(
          "[audit-stats] groupBy={} from={} to={} granularity={} fetched={}",
          query.groupBy(),
          effectiveFrom,
          effectiveTo,
          query.granularity(),
          events.size());
    }

    Map<String, List<AuditEventEntity>> grouped =
        events.stream().collect(Collectors.groupingBy(e -> getGroupKey(e, query.groupBy())));

    List<AuditStatsGroup> groups =
        grouped.entrySet().stream()
            .map(entry -> aggregateGroup(entry.getKey(), entry.getValue(), query.granularity()))
            .sorted(Comparator.comparing(AuditStatsGroup::key))
            .toList();

    return new AuditStatsResult(
        query.groupBy(), effectiveFrom, effectiveTo, query.granularity(), groups);
  }

  private static String getGroupKey(AuditEventEntity entity, String groupBy) {
    String value =
        switch (groupBy) {
          case "category" -> entity.getCategory();
          case "callerApp" -> entity.getCallerApp();
          case "callerRun" -> entity.getCallerRun();
          case "operator" -> entity.getOperator();
          case "tenantId" -> entity.getTenantId();
          case "agentId" -> entity.getAgentId();
          default ->
              throw new BadRequestException(
                  SystemErrorCode.INVALID_ARGUMENT, "Invalid groupBy: " + groupBy);
        };
    return value == null ? "null" : value;
  }

  private AuditStatsGroup aggregateGroup(
      String key, List<AuditEventEntity> events, Granularity granularity) {
    long acquireCount = 0;
    long acquireFailureCount = 0;
    long releaseCount = 0;
    long totalLifetimeMs = 0;
    long maxLifetimeMs = 0;
    long lifetimeCount = 0;

    for (AuditEventEntity e : events) {
      String eventType = e.getEventType();
      String outcome = e.getOutcome();

      if ("ACQUIRE".equals(eventType)) {
        if ("SUCCESS".equals(outcome)) {
          acquireCount++;
        } else if ("FAILURE".equals(outcome)) {
          acquireFailureCount++;
        }
      } else if ("RELEASE".equals(eventType)) {
        releaseCount++;

        if ("SUCCESS".equals(outcome) && e.getSlotLifetimeMs() != null) {
          totalLifetimeMs += e.getSlotLifetimeMs();
          maxLifetimeMs = Math.max(maxLifetimeMs, e.getSlotLifetimeMs());
          lifetimeCount++;
        }
      }
    }

    long avgLifetimeMs = lifetimeCount > 0 ? totalLifetimeMs / lifetimeCount : 0;

    List<AuditStatsBucket> buckets =
        granularity != null ? aggregateBuckets(events, granularity) : null;

    return new AuditStatsGroup(
        key,
        acquireCount,
        acquireFailureCount,
        releaseCount,
        avgLifetimeMs,
        maxLifetimeMs,
        totalLifetimeMs,
        buckets);
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private List<AuditStatsBucket> aggregateBuckets(
      List<AuditEventEntity> events, Granularity granularity) {
    Map<Instant, MutableStats> bucketMap = new TreeMap<>();

    for (AuditEventEntity e : events) {
      Instant bucketStart = getBucketStart(e.getOccurredAt(), granularity);
      MutableStats stats = bucketMap.computeIfAbsent(bucketStart, k -> new MutableStats());

      String eventType = e.getEventType();
      String outcome = e.getOutcome();

      if ("ACQUIRE".equals(eventType)) {
        if ("SUCCESS".equals(outcome)) {
          stats.acquireCount++;
        } else if ("FAILURE".equals(outcome)) {
          stats.acquireFailureCount++;
        }
      } else if ("RELEASE".equals(eventType)) {
        stats.releaseCount++;
        if ("SUCCESS".equals(outcome) && e.getSlotLifetimeMs() != null) {
          stats.totalLifetimeMs += e.getSlotLifetimeMs();
          stats.maxLifetimeMs = Math.max(stats.maxLifetimeMs, e.getSlotLifetimeMs());
          stats.lifetimeCount++;
        }
      }
    }

    return bucketMap.entrySet().stream()
        .map(
            entry -> {
              MutableStats s = entry.getValue();
              long avgLifetimeMs = s.lifetimeCount > 0 ? s.totalLifetimeMs / s.lifetimeCount : 0;
              return new AuditStatsBucket(
                  entry.getKey(),
                  s.acquireCount,
                  s.acquireFailureCount,
                  s.releaseCount,
                  avgLifetimeMs,
                  s.maxLifetimeMs,
                  s.totalLifetimeMs);
            })
        .toList();
  }

  private static Instant getBucketStart(Instant instant, Granularity granularity) {
    return switch (granularity) {
      case HOUR -> instant.truncatedTo(java.time.temporal.ChronoUnit.HOURS);
      case DAY -> instant.truncatedTo(java.time.temporal.ChronoUnit.DAYS);
    };
  }

  private static final class MutableStats {
    long acquireCount;
    long acquireFailureCount;
    long releaseCount;
    long totalLifetimeMs;
    long maxLifetimeMs;
    long lifetimeCount;
  }

  public List<AuditEventView> slotHistory(String slotId) {
    List<AuditEventView> history =
        repository.findBySlotIdOrderByOccurredAtAscIdAsc(slotId).stream()
            .map(AuditQueryService::toView)
            .toList();
    if (log.isDebugEnabled()) {
      log.debug("[audit-query] slotHistory slotId={} items={}", slotId, history.size());
    }
    return history;
  }

  public boolean acquiredByOwner(String slotId, String ownerUserId) {
    return repository.existsBySlotIdAndEventTypeAndOwnerUserIdAndOutcome(
        slotId, AuditEventType.ACQUIRE.name(), ownerUserId, AuditEventRecord.OUTCOME_SUCCESS);
  }

  public boolean acquiredBy(String slotId, String operator) {
    return repository.existsBySlotIdAndEventTypeAndOperatorAndOutcomeAndOwnerUserIdIsNull(
        slotId, AuditEventType.ACQUIRE.name(), operator, AuditEventRecord.OUTCOME_SUCCESS);
  }

  public Optional<SweeperReclaim> sweeperReclaimOf(String slotId) {
    return repository
        .findFirstBySlotIdAndEventTypeAndTriggerSourceAndOutcomeOrderByOccurredAtDesc(
            slotId,
            AuditEventType.RELEASE.name(),
            TriggerSource.SWEEPER.name(),
            AuditEventRecord.OUTCOME_SUCCESS)
        .map(AuditQueryService::toSweeperReclaim);
  }

  public record SweeperReclaim(Instant occurredAt, Instant expiresAt) {}

  private static SweeperReclaim toSweeperReclaim(AuditEventEntity entity) {
    return new SweeperReclaim(entity.getOccurredAt(), parseReclaimExpiresAt(entity));
  }

  private static Instant parseReclaimExpiresAt(AuditEventEntity entity) {
    String detailJson = entity.getDetailJson();
    if (detailJson == null) {
      return null;
    }
    try {
      JsonNode node = KailashMetaJson.mapper().readTree(detailJson).get("expiresAt");
      if (node == null || node.isNull()) {
        return null;
      }
      String expiresAtText = node.asText();
      if (expiresAtText.isBlank()) {
        return null;
      }
      return Instant.parse(expiresAtText);
    } catch (JacksonException | DateTimeParseException e) {
      log.warn(
          "[audit-query] reclaim detail expiresAt unparsable, slotId={}, raw={}",
          entity.getSlotId(),
          detailJson,
          e);
      return null;
    }
  }

  public long purge(Instant before) {

    Instant minRetentionCutoff = Instant.now().minus(MIN_RETENTION);
    if (before.isAfter(minRetentionCutoff)) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "purge before must be older than "
              + MIN_RETENTION
              + " (min retention window), got: "
              + before);
    }
    long deleted =
        repository.deleteByOccurredAtLessThanAndEventTypeNotIn(
            before, List.of(AuditEventType.AUDIT_PURGE.name(), AuditEventType.AUDIT_EXPORT.name()));
    auditService.record(
        AuditEventRecord.builder()
            .eventType(AuditEventType.AUDIT_PURGE)
            .outcome(AuditEventRecord.OUTCOME_SUCCESS)
            .operator(AuthContext.get().username())
            .triggerSource(TriggerSource.API)
            .detailJson(purgeDetailJson(before, deleted))
            .build());
    log.info("[audit-query] purge before={} purged={}", before, deleted);
    return deleted;
  }

  public long deleteExpired(Instant cutoff) {
    return repository.deleteByOccurredAtLessThan(cutoff);
  }

  public void recordExport(AuditEventQuery query, long exported) {
    auditService.record(
        AuditEventRecord.builder()
            .eventType(AuditEventType.AUDIT_EXPORT)
            .outcome(AuditEventRecord.OUTCOME_SUCCESS)
            .operator(AuthContext.get().username())
            .triggerSource(TriggerSource.API)
            .detailJson(exportDetailJson(query, exported))
            .build());
    log.info("[audit-query] export recorded items={}", exported);
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private static String purgeDetailJson(Instant before, long deleted) {
    Map<String, Object> detail = new LinkedHashMap<>();
    detail.put("before", before.toString());
    detail.put("purged", deleted);
    return KailashMetaJson.mapper().writeValueAsString(detail);
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private static String exportDetailJson(AuditEventQuery query, long exported) {
    Map<String, Object> detail = new LinkedHashMap<>();
    detail.put("slotId", query.slotId());
    detail.put("callerApp", query.callerApp());
    detail.put("callerRun", query.callerRun());
    detail.put("category", query.category());
    detail.put("operator", query.operator());
    detail.put("eventType", query.eventType());
    detail.put("outcome", query.outcome());
    detail.put("triggerSource", query.triggerSource());
    detail.put("from", query.from() == null ? null : query.from().toString());
    detail.put("to", query.to() == null ? null : query.to().toString());
    detail.put("exported", exported);
    return KailashMetaJson.mapper().writeValueAsString(detail);
  }

  private static ParsedSort parseSort(String raw) {
    String[] parts = raw.split(",");
    if (parts.length > 2 || parts[0].isBlank()) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "sort must be 'field' or 'field,asc|desc', got: " + raw);
    }
    boolean asc = true;
    if (parts.length == 2) {
      String direction = parts[1].trim().toLowerCase(Locale.ROOT);
      if ("asc".equals(direction)) {
        asc = true;
      } else if ("desc".equals(direction)) {
        asc = false;
      } else {
        throw new BadRequestException(
            KailashErrorCode.INVALID_ARGUMENT,
            "sort direction must be asc or desc, got: " + parts[1]);
      }
    }
    String field = parts[0].trim();
    if (!SORT_FIELDS.contains(field)) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "sort field must be one of " + SORT_FIELDS + ", got: " + field);
    }
    return new ParsedSort(field, asc);
  }

  private record ParsedSort(String field, boolean asc) {}

  private static AuditEventView toView(AuditEventEntity entity) {
    JsonNode detail = null;
    if (entity.getDetailJson() != null) {
      try {
        detail = KailashMetaJson.mapper().readTree(entity.getDetailJson());
      } catch (JacksonException e) {
        throw new InternalErrorException(
            SystemErrorCode.JSON_PARSE_ERROR,
            "corrupt detail json in ka_audit_event, id=" + entity.getId(),
            e);
      }
    }
    return new AuditEventView(
        entity.getId(),
        entity.getEventType(),
        entity.getOccurredAt(),
        entity.getOutcome(),
        entity.getSlotId(),
        entity.getCategory(),
        entity.getCallerApp(),
        entity.getCallerRun(),
        entity.getOperator(),

        entity.getOwnerUserId(),
        entity.getTenantId(),
        entity.getAgentId(),
        entity.getExecutionPool(),
        entity.getTriggerSource(),
        entity.getFailureReason(),
        entity.getDurationMs(),
        entity.getResourceName(),
        entity.getSnapshotId(),
        entity.getSlotLifetimeMs(),
        detail);
  }
}
