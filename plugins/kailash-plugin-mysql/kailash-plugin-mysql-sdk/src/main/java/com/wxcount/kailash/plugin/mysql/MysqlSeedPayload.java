/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql;

import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import java.util.List;

/**
 * Consumer content payload for the MySQL slot (produced by the engine translating {@link
 * MysqlSlotSpec}) — the admin credential is not carried in this type; seedSql can only execute
 * within the slot user's privilege scope (this database), and statements outside it fail with a
 * privilege error.
 */
@JsonTypeName("mysql")
public record MysqlSeedPayload(List<String> seedSql) implements SeedPayload {}
