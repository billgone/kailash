/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.rabbitmq;

import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.spi.SpecModule;
import java.util.Map;

/** RabbitMQ plugin DTO registration. */
public class RabbitmqSpecModule implements SpecModule {
  @Override
  public Class<? extends SlotSpec> slotSpecType() {
    return RabbitmqSlotSpec.class;
  }

  @Override
  public Class<? extends ResourceConnection> connectionType() {
    return RabbitmqConnection.class;
  }

  @Override
  public Map<String, String> urlsOf(ResourceConnection connection, SlotCredentials credentials) {

    return ((RabbitmqConnection) connection).deriveUrls(credentials);
  }

  @Override
  public Class<? extends SeedSpec> seedSpecType() {
    return RabbitmqSeedSpec.class;
  }

  @Override
  public Class<? extends SeedPayload> payloadType() {
    return RabbitmqSeedPayload.class;
  }

  @Override
  public ShellSpec toShellSpec(SlotSpec spec) {
    return RabbitmqSpecTranslator.toShellSpec((RabbitmqSlotSpec) spec);
  }

  @Override
  public SeedPayload toSeedPayload(SlotSpec spec) {
    return RabbitmqSpecTranslator.toSeedPayload((RabbitmqSlotSpec) spec);
  }

  @Override
  public SeedPayload toSeedPayload(SlotSpec persistedSpec, SeedSpec requestSeed) {

    return RabbitmqSpecTranslator.toSeedPayload((RabbitmqSeedSpec) requestSeed);
  }

  @Override
  public String description() {
    return "A RabbitMQ vhost. Use when you need an isolated vhost with its own AMQP account for "
        + "messaging tests or experiments - one slot = an empty vhost shell on a shared RabbitMQ instance "
        + "+ a dedicated credential pair with full permissions on the group's vhosts.";
  }

  @Override
  public String usage() {
    return """
        Acquire example: {"spec": {"category": "rabbitmq", "vhostName": "mytest", "timeoutSeconds": 900, "callerApp": "my-suite", "callerRun": "run-1"}}
        Returns: connection = structured fields (scheme=amqp, host/port, vhost = your vhost, managementUrl = the instance's management API/UI base), urls = amqp (no credentials) and amqpAuth (credentials in the URL userinfo), both already carrying your vhost as the path; resourceName = the vhost name (kg-<8hex>-mytest), credentials.username/password = the group user (granted full permissions on every vhost of the group).
        Usage: connect any AMQP client with the amqp/amqpAuth url - credentials.username/password carries no user tags, so it cannot log into the management UI (connection.managementUrl is for browsing as an administrator).
        Notes: vhostName optional (empty = purely random name); precreateResource omitted/true creates the vhost shell (explicit false -> 400); seed = a declarative topology list (exchanges/queues/bindings, idempotently declared on provision, no messages preloaded); snapshot/restore is a structural topology snapshot (message bodies not included); single 4.x instance, no version routing (supportedVersions empty).""";
  }
}
