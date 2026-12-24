/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.es.driver;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.elasticsearch._types.FieldValue;
import co.elastic.clients.elasticsearch._types.SortOrder;
import co.elastic.clients.elasticsearch.core.BulkRequest;
import co.elastic.clients.elasticsearch.core.BulkResponse;
import co.elastic.clients.elasticsearch.core.SearchResponse;
import co.elastic.clients.elasticsearch.core.bulk.BulkOperation;
import co.elastic.clients.elasticsearch.core.bulk.IndexOperation;
import co.elastic.clients.elasticsearch.core.search.Hit;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.spi.SnapshotNotFoundException;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import com.wxcount.kailash.sdk.spi.SnapshotStoreException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

@Slf4j

@SuppressWarnings({"PMD.CouplingBetweenObjects", "PMD.CloseResource"})
final class EsSnapshotOps {

  static final int DEFAULT_SNAPSHOT_SIZE = 10_000;

  private static final String PIT_KEEP_ALIVE = "5m";

  private static final String SHARD_DOC_FIELD = "_shard_doc";

  private static final ObjectMapper JSON_MAPPER = new ObjectMapper();

  private final EsRuntime runtime;

  private final SnapshotStore snapshotStore;

  private final EsPluginProperties properties;

  EsSnapshotOps(EsRuntime runtime, SnapshotStore snapshotStore, EsPluginProperties properties) {
    this.runtime = runtime;
    this.snapshotStore = snapshotStore;
    this.properties = properties;
  }

  String snapshot(ShellRequest req) {
    String indexName = req.resourceName();
    String snapshotRef = "es-snap-" + UUID.randomUUID();
    InstanceHandle instance = ElasticsearchSlotDriver.requireShellInstance(req);
    ElasticsearchClient client = runtime.clientFor(instance);

    JsonNode capturedIndexConfig = captureIndexConfigRaw(req, indexName);
    try {

      List<EsSnapshotDoc> docs =
          runtime.submitFor(
              instance,
              SlotErrorCode.SNAPSHOT_FAILED,
              EsRuntime.AWAIT_LONG_IO_SECONDS,
              () -> snapshotDocsByPit(client, runtime.longIoClientFor(instance), indexName));
      snapshotStore.save(
          snapshotRef,
          EsSnapshotCodec.encode(new EsSnapshotBundle(req.slotId(), capturedIndexConfig, docs)));
      log.info(
          "[es-driver] snapshot slotId={}, index={}, ref={}, docs={}",
          req.slotId(),
          indexName,
          snapshotRef,
          docs.size());
      return snapshotRef;
    } catch (InternalErrorException iee) {

      log.error("[es-driver] snapshot failed, slotId={}, index={}", req.slotId(), indexName, iee);
      throw iee;
    } catch (RuntimeException e) {

      log.error("[es-driver] snapshot failed, slotId={}, index={}", req.slotId(), indexName, e);
      throw new InternalErrorException(SlotErrorCode.SNAPSHOT_FAILED, e);
    }
  }

  private List<EsSnapshotDoc> snapshotDocsByPit(
      ElasticsearchClient client, ElasticsearchClient searchClient, String indexName)
      throws java.io.IOException {
    String pitId;
    try {
      pitId =
          client
              .openPointInTime(o -> o.index(indexName).keepAlive(t -> t.time(PIT_KEEP_ALIVE)))
              .id();
    } catch (ElasticsearchException e) {
      if (isIndexNotFound(e)) {

        return emptySnapshot();
      }
      throw e;
    }
    try {
      List<EsSnapshotDoc> docs = new ArrayList<>();
      long totalBytes = 0;
      List<FieldValue> searchAfter = null;
      while (true) {

        final List<FieldValue> after = searchAfter;
        SearchResponse<Map> resp =
            searchClient.search(
                s -> {

                  s.pit(p -> p.id(pitId).keepAlive(t -> t.time(PIT_KEEP_ALIVE)))
                      .size(DEFAULT_SNAPSHOT_SIZE)
                      .query(q -> q.matchAll(m -> m))

                      .sort(so -> so.field(f -> f.field(SHARD_DOC_FIELD).order(SortOrder.Asc)));
                  if (after != null) {
                    s.searchAfter(after);
                  }
                  return s;
                },
                Map.class);
        List<Hit<Map>> hits = resp.hits().hits();
        if (hits.isEmpty()) {
          break;
        }
        for (Hit<Map> hit : hits) {
          EsSnapshotDoc doc = new EsSnapshotDoc(hit.id(), hit.source());

          totalBytes += docBytes(doc);
          if (totalBytes > properties.getSnapshotMaxBytes()) {
            throw new InternalErrorException(
                SlotErrorCode.SNAPSHOT_FAILED,
                "elasticsearch snapshot exceeds memory limit "
                    + properties.getSnapshotMaxBytes()
                    + " bytes (index="
                    + indexName
                    + ", already read "
                    + totalBytes
                    + " bytes) — not silently truncated; raise"
                    + " kailash.plugin.elasticsearch.snapshot-max-bytes or reduce data");
          }
          docs.add(doc);
        }
        if (hits.size() < DEFAULT_SNAPSHOT_SIZE) {

          break;
        }
        searchAfter = hits.get(hits.size() - 1).sort();
      }
      log.info(
          "[es-driver] snapshot paged: index={}, docs={}, bytes={}",
          indexName,
          docs.size(),
          totalBytes);
      return docs;
    } finally {
      closePitQuietly(client, pitId, indexName);
    }
  }

  private static void closePitQuietly(ElasticsearchClient client, String pitId, String indexName) {
    try {
      client.closePointInTime(c -> c.id(pitId));
    } catch (RuntimeException | java.io.IOException e) {
      log.warn(
          "[es-driver] close PIT failed (expires via keep_alive, bounded leak): index={}, pitId={}",
          indexName,
          pitId,
          e);
    }
  }

  private static long docBytes(EsSnapshotDoc doc) {
    return JSON_MAPPER.writeValueAsBytes(doc).length;
  }

  @SuppressWarnings("PMD.ExceptionAsFlowControl")
  void restoreSameNamespace(SeedRequest req, String snapshotRef) {
    String indexName = req.resourceName();
    if (indexName.endsWith("-")) {

      log.warn(
          "[es-driver] restore skipped (namespace-only slot, no kailash-owned index): slotId={},"
              + " ref={}",
          req.slotId(),
          snapshotRef);
      return;
    }
    EsSnapshotBundle bundle;
    try {
      bundle = EsSnapshotCodec.decode(snapshotStore.load(snapshotRef));
    } catch (SnapshotNotFoundException e) {
      throw new InternalErrorException(
          SlotErrorCode.RESTORE_FAILED, "snapshot not found in store, snapshotRef=" + snapshotRef);
    } catch (JacksonException | IllegalStateException | SnapshotStoreException e) {

      throw new InternalErrorException(
          SlotErrorCode.RESTORE_FAILED,
          "snapshot payload corrupt or unreadable, ref=" + snapshotRef,
          e);
    }
    List<EsSnapshotDoc> docs = bundle.docs();

    JsonNode indexConfig = stripEsGeneratedIndexSettings(stripAliases(bundle.indexConfig()));

    ElasticsearchClient client = EsRuntime.slotClientFor(req);
    try {

      runtime.submitFor(
          req.instance(),
          SlotErrorCode.RESTORE_FAILED,
          EsRuntime.AWAIT_LONG_IO_SECONDS,
          () -> {

            EsIndices.deleteIndexIfExists(client, req.slotId(), indexName);

            String body =
                indexConfig == null ? "{\"mappings\":{},\"settings\":{}}" : indexConfig.toString();
            EsRuntime.RawResponse createResp =
                EsRuntime.performRawRequest(req, "PUT", "/" + indexName, body);
            if (!createResp.isOk()) {
              throw new InternalErrorException(
                  SlotErrorCode.RESTORE_FAILED,
                  "create index from snapshot failed: HTTP "
                      + createResp.status()
                      + ", index="
                      + indexName
                      + ", ES says: "
                      + createResp.body());
            }

            if (!docs.isEmpty()) {

              ElasticsearchClient bulkClient =
                  EsRuntime.slotClientFor(req, EsRuntime.LONG_IO_TIMEOUT_CONFIG);
              List<BulkOperation> operations = new ArrayList<>(docs.size());
              for (EsSnapshotDoc doc : docs) {
                operations.add(
                    BulkOperation.of(
                        o ->
                            o.index(
                                IndexOperation.of(
                                    i -> i.index(indexName).id(doc.id()).document(doc.source())))));
              }
              BulkResponse response =
                  bulkClient.bulk(BulkRequest.of(b -> b.operations(operations)));
              if (response.errors()) {
                throw new InternalErrorException(
                    SlotErrorCode.RESTORE_FAILED,
                    "bulk restore failed: " + response.items().size() + " items");
              }
              client.indices().refresh(r -> r.index(indexName));
            }
            return null;
          });
      log.info(
          "[es-driver] restore slotId={}, index={}, ref={}, docs={}",
          req.slotId(),
          indexName,
          snapshotRef,
          docs.size());
    } catch (InternalErrorException iee) {

      log.error(
          "[es-driver] restore failed, slotId={}, index={}, ref={}",
          req.slotId(),
          indexName,
          snapshotRef,
          iee);
      throw iee;
    } catch (Exception e) {
      log.error(
          "[es-driver] restore failed, slotId={}, index={}, ref={}",
          req.slotId(),
          indexName,
          snapshotRef,
          e);
      throw new InternalErrorException(SlotErrorCode.RESTORE_FAILED, e);
    }
  }

  private static JsonNode stripAliases(JsonNode indexConfig) {
    if (!(indexConfig instanceof ObjectNode obj) || !obj.has("aliases")) {
      return indexConfig;
    }

    ObjectNode copy = (ObjectNode) indexConfig.deepCopy();
    copy.remove("aliases");
    log.info("[es-driver] restore stripped snapshot aliases (consumer-owned, not restored)");
    return copy;
  }

  private static final List<String> ES_GENERATED_INDEX_SETTINGS =
      List.of("uuid", "creation_date", "provided_name", "version", "history");

  static JsonNode stripEsGeneratedIndexSettings(JsonNode indexConfig) {
    if (!(indexConfig instanceof ObjectNode obj)
        || !(obj.get("settings") instanceof ObjectNode settings)) {
      return indexConfig;
    }
    if (!(settings.get("index") instanceof ObjectNode indexSection)) {
      return indexConfig;
    }
    boolean hasAny = false;
    for (String key : ES_GENERATED_INDEX_SETTINGS) {
      if (indexSection.has(key)) {
        hasAny = true;
        break;
      }
    }
    if (!hasAny) {

      return indexConfig;
    }

    ObjectNode copy = (ObjectNode) indexConfig.deepCopy();
    ObjectNode copyIndex = (ObjectNode) ((ObjectNode) copy.get("settings")).get("index");
    for (String key : ES_GENERATED_INDEX_SETTINGS) {
      copyIndex.remove(key);
    }
    log.info(
        "[es-driver] restore stripped ES-generated index settings (read-only metadata, ES"
            + " rejects them on create: uuid/creation_date/provided_name/version/history)");
    return copy;
  }

  static JsonNode captureIndexConfigRaw(ShellRequest req, String indexName) {
    EsRuntime.RawResponse resp;
    try {
      resp = EsRuntime.performRawRequest(req, "GET", "/" + indexName, null);
    } catch (InternalErrorException e) {

      throw new InternalErrorException(
          SlotErrorCode.SNAPSHOT_FAILED,
          "capture indexConfig failed: index=" + indexName + " (transport: " + e.getMessage() + ")",
          e);
    }
    if (resp.status() == 404) {

      return null;
    }
    if (!resp.isOk()) {

      throw new InternalErrorException(
          SlotErrorCode.SNAPSHOT_FAILED,
          "capture indexConfig failed: HTTP "
              + resp.status()
              + ", index="
              + indexName
              + ", ES says: "
              + resp.body());
    }
    JsonNode root;
    try {
      root = JSON_MAPPER.readTree(resp.body());
    } catch (JacksonException | IllegalStateException e) {

      throw new InternalErrorException(
          SlotErrorCode.SNAPSHOT_FAILED,
          "capture indexConfig response is not valid JSON: index="
              + indexName
              + ", ES says: "
              + resp.body(),
          e);
    }
    JsonNode inner = root.get(indexName);
    if (inner == null) {

      throw new InternalErrorException(
          SlotErrorCode.SNAPSHOT_FAILED,
          "capture indexConfig response missing index key: index="
              + indexName
              + ", ES says: "
              + resp.body());
    }
    return inner;
  }

  private static boolean isIndexNotFound(ElasticsearchException e) {
    return e.error() != null
        && e.error().type() != null
        && e.error().type().contains("index_not_found");
  }

  private static List<EsSnapshotDoc> emptySnapshot() {
    return List.of();
  }
}
