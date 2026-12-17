/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg.driver;

import com.wxcount.kailash.sdk.spi.SnapshotStore;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class PgSnapshotManagerTest {

  private final SnapshotStore snapshotStore = mock(SnapshotStore.class);

  private final SchemaDdlSource schemaDdlSource = (instance, schema, serverMajor) -> "-- stub ddl";

  private final PgInstanceConnections connections = new PgInstanceConnections(h -> null, h -> null);

  @Test
  void constructor_nullConnections_throwsNpeNamingConnections() {
    assertThatThrownBy(() -> new PgSnapshotManager(null, snapshotStore, schemaDdlSource))
        .isInstanceOf(NullPointerException.class)
        .hasMessage("connections");
  }

  @Test
  void constructor_nullSnapshotStore_throwsNpeNamingSnapshotStore() {
    assertThatThrownBy(() -> new PgSnapshotManager(connections, null, schemaDdlSource))
        .isInstanceOf(NullPointerException.class)
        .hasMessage("snapshotStore");
  }

  @Test
  void constructor_nullSchemaDdlSource_throwsNpeNamingSchemaDdlSource() {
    assertThatThrownBy(() -> new PgSnapshotManager(connections, snapshotStore, null))
        .isInstanceOf(NullPointerException.class)
        .hasMessage("schemaDdlSource");
  }
}
