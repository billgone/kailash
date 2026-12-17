/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.hatchet;

import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.spi.SpecModule;
import java.util.Map;

/** Hatchet plugin DTO registration (no seed - seedSpecType() uses the interface default null). */
public class HatchetSpecModule implements SpecModule {
  @Override
  public Class<? extends SlotSpec> slotSpecType() {
    return HatchetSlotSpec.class;
  }

  @Override
  public Class<? extends ResourceConnection> connectionType() {
    return HatchetConnection.class;
  }

  @Override
  public Map<String, String> urlsOf(ResourceConnection connection, SlotCredentials credentials) {

    return ((HatchetConnection) connection).deriveUrls(credentials);
  }

  @Override
  public String description() {
    return "A Hatchet workflow-engine tenant. Use when you need an isolated hatchet tenant (with a "
        + "gRPC/API token) to run workflow tests - one slot = a dedicated tenant + token on a shared "
        + "hatchet instance.";
  }

  @Override
  public String usage() {
    return """
        Acquire example: {"spec": {"category": "hatchet", "timeoutSeconds": 900, "callerApp": "my-suite", "callerRun": "run-1"}}
        Returns: connection = structured fields (scheme is null - a bare gRPC address has no scheme - host/port, managementUrl = the instance's REST address, nullable), urls = grpc (the bare host:port - the category's only key); credentials.token = the tenant token, resourceName = the tenant UUID.
        Usage: connect a hatchet SDK to the grpc url with the token (the standard HATCHET_CLIENT_HOST_PORT / HATCHET_CLIENT_TOKEN env vars) to register workers / trigger workflows; REST calls go to connection.managementUrl with the token as Bearer.
        Notes: the spec has no own fields and no seed (workflow definitions are registered by client workers, not via seed); precreateResource omitted/true creates the tenant (explicit false -> 400); credential groups not supported (non-null requestedCredentials -> 400).""";
  }
}
