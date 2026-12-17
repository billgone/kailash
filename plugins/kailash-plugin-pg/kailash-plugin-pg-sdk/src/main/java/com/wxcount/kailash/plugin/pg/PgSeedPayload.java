/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg;

import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import java.util.List;

/**
 * Carrier for the consumer-declared content of a PG slot (produced by the engine translating {@link
 * PgSlotSpec}, handed to the driver's provision / restore(SeedRequest) together with the {@code
 * SeedRequest}).
 *
 * <p>Admin credentials cannot fit into this type (SeedPayload and ShellRequest are mutually
 * exclusive in their parameters) - whatever its content, seedSql can only run inside the slot
 * role's privilege scope (42501 is the out-of-scope signal).
 *
 * @param seedSql consumer SQL statement list (the seed content finalized at acquire)
 * @author kailash-sdk
 * @since 0.3.0
 */
@JsonTypeName("postgresql")
public record PgSeedPayload(List<String> seedSql) implements SeedPayload {}
