/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg.driver;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PgFkTopoPlannerTest {

  private static final String SCHEMA = "tenant_plan";

  private static final String FK_SQL =
      "SELECT"
          + " child_c.relname AS child_table,"
          + " parent_c.relname AS parent_table,"
          + " con.conname AS constraint_name,"
          + " con.condeferrable AS is_deferrable,"
          + " pg_catalog.pg_get_constraintdef(con.oid) AS constraint_def"
          + " FROM pg_catalog.pg_constraint con"
          + " JOIN pg_catalog.pg_class child_c ON child_c.oid = con.conrelid"
          + " JOIN pg_catalog.pg_class parent_c ON parent_c.oid = con.confrelid"
          + " WHERE con.contype = 'f' AND child_c.relnamespace = to_regnamespace(?)";

  @Test
  void plan_acyclicFkChain_ordersParentsBeforeChildren() {
    JdbcTemplate jdbc = mock(JdbcTemplate.class);
    when(jdbc.queryForList(FK_SQL, SCHEMA))
        .thenReturn(
            List.of(
                fkRow("t_b", "t_a", "t_b_a_fkey", true, "FOREIGN KEY (a_id) REFERENCES t_a(id)"),
                fkRow("t_c", "t_b", "t_c_b_fkey", true, "FOREIGN KEY (b_id) REFERENCES t_b(id)")));

    PgFkTopoPlanner.FkTopoPlan plan =
        PgFkTopoPlanner.plan(jdbc, SCHEMA, List.of("t_a", "t_b", "t_c"));

    assertThat(plan.insertOrder()).containsExactly("t_a", "t_b", "t_c");
    assertThat(plan.cycleBatches()).isNull();

    verify(jdbc).queryForList(FK_SQL, SCHEMA);
  }

  @Test
  void plan_noFkEdges_allSingleBatchesInDictionaryOrder() {
    JdbcTemplate jdbc = mock(JdbcTemplate.class);
    when(jdbc.queryForList(FK_SQL, SCHEMA)).thenReturn(List.of());

    PgFkTopoPlanner.FkTopoPlan plan =
        PgFkTopoPlanner.plan(jdbc, SCHEMA, List.of("t_a", "t_b", "t_c"));

    assertThat(plan.insertOrder()).containsExactly("t_a", "t_b", "t_c");
    assertThat(plan.cycleBatches()).isNull();
  }

  @Test
  void plan_bidirectionalFkCycle_batchedWithConstraintsRecorded() {
    JdbcTemplate jdbc = mock(JdbcTemplate.class);
    when(jdbc.queryForList(FK_SQL, SCHEMA))
        .thenReturn(
            List.of(
                fkRow(
                    "t_a",
                    "t_b",
                    "t_a_b_fkey",
                    true,
                    "FOREIGN KEY (b_id) REFERENCES t_b(id) DEFERRABLE INITIALLY DEFERRED"),
                fkRow(
                    "t_b",
                    "t_a",
                    "t_b_a_fkey",
                    true,
                    "FOREIGN KEY (a_id) REFERENCES t_a(id) DEFERRABLE INITIALLY DEFERRED")));

    PgFkTopoPlanner.FkTopoPlan plan = PgFkTopoPlanner.plan(jdbc, SCHEMA, List.of("t_a", "t_b"));

    assertThat(plan.insertOrder()).containsExactly("t_a", "t_b");
    assertThat(plan.cycleBatches()).hasSize(1);
    FkCycleBatch batch = plan.cycleBatches().get(0);
    assertThat(batch.tables()).containsExactly("t_a", "t_b");

    assertThat(batch.constraintsDeferrable()).isTrue();

    assertThat(batch.constraints())
        .containsExactlyInAnyOrder(
            new FkConstraint(
                "t_a",
                "t_a_b_fkey",
                "FOREIGN KEY (b_id) REFERENCES t_b(id) DEFERRABLE INITIALLY DEFERRED"),
            new FkConstraint(
                "t_b",
                "t_b_a_fkey",
                "FOREIGN KEY (a_id) REFERENCES t_a(id) DEFERRABLE INITIALLY DEFERRED"));
  }

  @Test
  void plan_cycleWithNonDeferrableFk_marksDropReAddBranch() {
    JdbcTemplate jdbc = mock(JdbcTemplate.class);
    when(jdbc.queryForList(FK_SQL, SCHEMA))
        .thenReturn(
            List.of(
                fkRow("t_a", "t_b", "t_a_b_fkey", false, "FOREIGN KEY (b_id) REFERENCES t_b(id)"),
                fkRow(
                    "t_b",
                    "t_a",
                    "t_b_a_fkey",
                    true,
                    "FOREIGN KEY (a_id) REFERENCES t_a(id) DEFERRABLE INITIALLY DEFERRED")));

    PgFkTopoPlanner.FkTopoPlan plan = PgFkTopoPlanner.plan(jdbc, SCHEMA, List.of("t_a", "t_b"));

    assertThat(plan.insertOrder()).containsExactly("t_a", "t_b");
    assertThat(plan.cycleBatches()).hasSize(1);
    FkCycleBatch batch = plan.cycleBatches().get(0);
    assertThat(batch.constraintsDeferrable()).isFalse();
    assertThat(batch.constraints()).hasSize(2);
  }

  @Test
  void plan_crossSchemaParent_edgeExcludedFromGraph() {
    JdbcTemplate jdbc = mock(JdbcTemplate.class);
    when(jdbc.queryForList(FK_SQL, SCHEMA))
        .thenReturn(
            List.of(
                fkRow(
                    "t_a",
                    "outside_tbl",
                    "t_a_out_fkey",
                    true,
                    "FOREIGN KEY (out_id) REFERENCES outside_tbl(id)")));

    PgFkTopoPlanner.FkTopoPlan plan = PgFkTopoPlanner.plan(jdbc, SCHEMA, List.of("t_a", "t_b"));

    assertThat(plan.insertOrder()).containsExactly("t_a", "t_b");
    assertThat(plan.cycleBatches()).isNull();
  }

  @Test
  void plan_selfReferenceFk_edgeSkipped() {
    JdbcTemplate jdbc = mock(JdbcTemplate.class);
    when(jdbc.queryForList(FK_SQL, SCHEMA))
        .thenReturn(
            List.of(
                fkRow(
                    "t_a",
                    "t_a",
                    "t_a_self_fkey",
                    true,
                    "FOREIGN KEY (self_id) REFERENCES t_a(id)")));

    PgFkTopoPlanner.FkTopoPlan plan = PgFkTopoPlanner.plan(jdbc, SCHEMA, List.of("t_a"));

    assertThat(plan.insertOrder()).containsExactly("t_a");
    assertThat(plan.cycleBatches()).isNull();
  }

  @Test
  void plan_emptyTableList_convergesToEmptyPlan() {
    JdbcTemplate jdbc = mock(JdbcTemplate.class);
    when(jdbc.queryForList(FK_SQL, SCHEMA)).thenReturn(List.of());

    PgFkTopoPlanner.FkTopoPlan plan = PgFkTopoPlanner.plan(jdbc, SCHEMA, List.of());

    assertThat(plan.insertOrder()).isEmpty();
    assertThat(plan.cycleBatches()).isNull();
  }

  @Test
  void plan_singleTable_convergesToSingleBatch() {
    JdbcTemplate jdbc = mock(JdbcTemplate.class);
    when(jdbc.queryForList(FK_SQL, SCHEMA)).thenReturn(List.of());

    PgFkTopoPlanner.FkTopoPlan plan = PgFkTopoPlanner.plan(jdbc, SCHEMA, List.of("t_only"));

    assertThat(plan.insertOrder()).containsExactly("t_only");
    assertThat(plan.cycleBatches()).isNull();
  }

  private static Map<String, Object> fkRow(
      String child, String parent, String constraintName, boolean deferrable, String definition) {
    return Map.of(
        "child_table",
        child,
        "parent_table",
        parent,
        "constraint_name",
        constraintName,
        "is_deferrable",
        deferrable,
        "constraint_def",
        definition);
  }
}
