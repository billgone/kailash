/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.es;

import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.spi.SpecModule;
import java.util.Map;

/** ES plugin DTO registration. */
public class EsSpecModule implements SpecModule {
  @Override
  public Class<? extends SlotSpec> slotSpecType() {
    return EsSlotSpec.class;
  }

  @Override
  public Class<? extends ResourceConnection> connectionType() {
    return EsConnection.class;
  }

  @Override
  public Map<String, String> urlsOf(ResourceConnection connection, SlotCredentials credentials) {

    return ((EsConnection) connection).deriveUrls(credentials);
  }

  @Override
  public Class<? extends SeedSpec> seedSpecType() {
    return EsSeedSpec.class;
  }

  @Override
  public Class<? extends SeedPayload> payloadType() {
    return EsSeedPayload.class;
  }

  @Override
  public ShellSpec toShellSpec(SlotSpec spec) {
    return EsSpecTranslator.toShellSpec((EsSlotSpec) spec);
  }

  @Override
  public SeedPayload toSeedPayload(SlotSpec spec) {
    return EsSpecTranslator.toSeedPayload((EsSlotSpec) spec);
  }

  @Override
  public SeedPayload toSeedPayload(SlotSpec persistedSpec, SeedSpec requestSeed) {
    return EsSpecTranslator.toSeedPayload((EsSlotSpec) persistedSpec, (EsSeedSpec) requestSeed);
  }

  @Override
  public String description() {
    return "An Elasticsearch index namespace. Use when you need an isolated ES index (or index prefix) "
        + "with its own account for search tests or experiments - one slot = a randomly named index "
        + "(or a pure namespace prefix) + a dedicated credential pair authorized by wildcard prefix.";
  }

  @Override
  public String usage() {
    return """
        Acquire example (creates an index): {"spec": {"category": "elasticsearch", "indexSuffix": "docs", "timeoutSeconds": 900, "callerApp": "my-suite", "callerRun": "run-1"}}
        Pure namespace (no index created, you manage your own): omit indexSuffix and pass "precreateResource": false - resourceName = the prefix kg-<group-hex>-, and any index you create under that prefix is within your grants.
        Returns: connection = structured fields (scheme=http, host/port = the cluster address), urls = http (the cluster base URL - ES's only key, no Auth variant); resourceName = the full index name kg-<group-hex>-docs (or the bare prefix), credentials.username/password = the dedicated account (grants are the wildcard kg-<group-hex>-*, regardless of whether the index exists).
        Usage: send ES REST requests to the http url with the returned credentials as basic auth (create index / index documents / search); your index is resourceName.
        Notes: precreateResource omitted = an index is created only when indexConfig is present; explicit true without indexConfig creates a bare dynamic-mapping index (searches silently return empty - a known pitfall); indexConfig can inline a create-index body (settings/mappings); seed can load documents; templates declares index templates kailash installs with admin credentials on your behalf (each name is a suffix - final name kg-<group-hex>-<name>; each body's index_patterns must start with the group prefix kg-<group-hex>-, or write the placeholder {GROUP_PREFIX} anywhere in the body - the group hex is random at acquire time, so kailash replaces the placeholder with the real prefix before validation and installs the replaced body).""";
  }
}
