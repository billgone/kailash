/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg.driver;

import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.jdbc.core.JdbcTemplate;

final class PgFkTopoPlanner {

  private PgFkTopoPlanner() {}

  static FkTopoPlan plan(JdbcTemplate jdbc, String schema, List<String> tables) {
    Set<String> tableSet = new HashSet<>(tables);
    List<FkEdge> edges = loadFkRelations(jdbc, schema, tableSet);

    Map<String, Set<String>> childrenOf = new ConcurrentHashMap<>();
    for (String table : tables) {
      childrenOf.put(table, new HashSet<>());
    }
    for (FkEdge edge : edges) {
      childrenOf.get(edge.parent()).add(edge.child());
    }
    Map<String, Integer> tableIndex = new ConcurrentHashMap<>();
    for (int i = 0; i < tables.size(); i++) {
      tableIndex.put(tables.get(i), i);
    }
    List<List<Integer>> sccMembers = tarjanScc(tables, tableIndex, childrenOf);
    List<List<Integer>> batchOrder =
        kahnTopSortBatches(schema, tables, tableIndex, edges, sccMembers);

    List<String> insertOrder = new ArrayList<>(tables.size());
    List<FkCycleBatch> cycleBatches = null;
    for (List<Integer> batch : batchOrder) {
      if (batch.size() == 1) {
        insertOrder.add(tables.get(batch.get(0)));
        continue;
      }
      Set<String> members = new HashSet<>();
      List<String> names = new ArrayList<>(batch.size());
      for (int member : batch) {
        members.add(tables.get(member));
        names.add(tables.get(member));
      }
      List<FkConstraint> constraints = new ArrayList<>();
      boolean allDeferrable = true;
      for (FkEdge edge : edges) {
        if (members.contains(edge.child()) && members.contains(edge.parent())) {
          constraints.add(new FkConstraint(edge.child(), edge.constraintName(), edge.definition()));
          allDeferrable &= edge.deferrable();
        }
      }
      if (cycleBatches == null) {
        cycleBatches = new ArrayList<>();
      }
      cycleBatches.add(new FkCycleBatch(names, allDeferrable, constraints));
      insertOrder.addAll(names);
    }
    return new FkTopoPlan(insertOrder, cycleBatches);
  }

  private static List<FkEdge> loadFkRelations(
      JdbcTemplate jdbc, String schema, Set<String> tableSet) {
    List<Map<String, Object>> fkRows =
        jdbc.queryForList(
            "SELECT"
                + " child_c.relname AS child_table,"
                + " parent_c.relname AS parent_table,"
                + " con.conname AS constraint_name,"
                + " con.condeferrable AS is_deferrable,"
                + " pg_catalog.pg_get_constraintdef(con.oid) AS constraint_def"
                + " FROM pg_catalog.pg_constraint con"
                + " JOIN pg_catalog.pg_class child_c ON child_c.oid = con.conrelid"
                + " JOIN pg_catalog.pg_class parent_c ON parent_c.oid = con.confrelid"
                + " WHERE con.contype = 'f' AND child_c.relnamespace = to_regnamespace(?)",
            schema);

    List<FkEdge> edges = new ArrayList<>(fkRows.size());
    for (Map<String, Object> row : fkRows) {
      String child = (String) row.get("child_table");
      String parent = (String) row.get("parent_table");

      if (!tableSet.contains(child) || !tableSet.contains(parent)) {
        continue;
      }

      if (child.equals(parent)) {
        continue;
      }
      edges.add(
          new FkEdge(
              child,
              parent,
              (String) row.get("constraint_name"),
              Boolean.TRUE.equals(row.get("is_deferrable")),
              (String) row.get("constraint_def")));
    }
    return edges;
  }

  private static List<List<Integer>> tarjanScc(
      List<String> tables, Map<String, Integer> tableIndex, Map<String, Set<String>> childrenOf) {
    int n = tables.size();

    int[][] adj = new int[n][];
    for (int i = 0; i < n; i++) {
      Set<String> children = childrenOf.get(tables.get(i));
      int[] row = new int[children.size()];
      int k = 0;
      for (String child : children) {
        row[k] = tableIndex.get(child);
        k++;
      }
      adj[i] = row;
    }
    int[] index = new int[n];
    int[] lowlink = new int[n];
    boolean[] onStack = new boolean[n];
    Arrays.fill(index, -1);
    Deque<Integer> tarjanStack = new ArrayDeque<>();

    Deque<int[]> frames = new ArrayDeque<>();
    List<List<Integer>> sccMembers = new ArrayList<>();
    int counter = 0;
    for (int root = 0; root < n; root++) {
      if (index[root] != -1) {
        continue;
      }
      index[root] = counter;
      lowlink[root] = counter;
      counter++;
      tarjanStack.push(root);
      onStack[root] = true;
      frames.push(new int[] {root, 0});
      while (!frames.isEmpty()) {
        int[] frame = frames.peek();
        int v = frame[0];
        if (frame[1] < adj[v].length) {
          int w = adj[v][frame[1]];
          frame[1]++;
          if (index[w] == -1) {

            index[w] = counter;
            lowlink[w] = counter;
            counter++;
            tarjanStack.push(w);
            onStack[w] = true;
            frames.push(new int[] {w, 0});
          } else if (onStack[w]) {

            lowlink[v] = Math.min(lowlink[v], index[w]);
          }
        } else {
          frames.pop();
          if (lowlink[v] == index[v]) {

            List<Integer> scc = new ArrayList<>();
            int w;
            do {
              w = tarjanStack.pop();
              onStack[w] = false;
              scc.add(w);
            } while (w != v);
            Collections.sort(scc);
            sccMembers.add(scc);
          }

          if (!frames.isEmpty()) {
            int parent = frames.peek()[0];
            lowlink[parent] = Math.min(lowlink[parent], lowlink[v]);
          }
        }
      }
    }
    return sccMembers;
  }

  private static List<List<Integer>> kahnTopSortBatches(
      String schema,
      List<String> tables,
      Map<String, Integer> tableIndex,
      List<FkEdge> edges,
      List<List<Integer>> sccMembers) {
    int batchCount = sccMembers.size();
    BatchEdges batchEdges = condenseToBatchEdges(tableIndex, edges, sccMembers);
    List<List<Integer>> order = traverseBatchesInTopoOrder(tables, sccMembers, batchEdges);

    if (order.size() != batchCount) {

      throw new InternalErrorException(
          SlotErrorCode.SNAPSHOT_FAILED,
          "topological order invariant violated: sorted "
              + order.size()
              + " of "
              + batchCount
              + " FK batches in schema "
              + schema);
    }
    return order;
  }

  private static BatchEdges condenseToBatchEdges(
      Map<String, Integer> tableIndex, List<FkEdge> edges, List<List<Integer>> sccMembers) {
    int batchCount = sccMembers.size();
    int[] sccOf = new int[tableIndex.size()];
    for (int b = 0; b < batchCount; b++) {
      for (int member : sccMembers.get(b)) {
        sccOf[member] = b;
      }
    }
    List<Set<Integer>> batchParents = new ArrayList<>(batchCount);
    List<Set<Integer>> batchChildren = new ArrayList<>(batchCount);
    for (int b = 0; b < batchCount; b++) {
      batchParents.add(new HashSet<>());
      batchChildren.add(new HashSet<>());
    }
    for (FkEdge edge : edges) {
      int childBatch = sccOf[tableIndex.get(edge.child())];
      int parentBatch = sccOf[tableIndex.get(edge.parent())];
      if (childBatch == parentBatch) {
        continue;
      }
      batchParents.get(childBatch).add(parentBatch);
      batchChildren.get(parentBatch).add(childBatch);
    }
    return new BatchEdges(batchParents, batchChildren);
  }

  private static List<List<Integer>> traverseBatchesInTopoOrder(
      List<String> tables, List<List<Integer>> sccMembers, BatchEdges batchEdges) {
    int batchCount = sccMembers.size();

    Map<String, Integer> batchByName = new ConcurrentHashMap<>();
    for (int b = 0; b < batchCount; b++) {
      batchByName.put(tables.get(sccMembers.get(b).get(0)), b);
    }
    NavigableSet<String> ready = new TreeSet<>();
    for (int b = 0; b < batchCount; b++) {
      if (batchEdges.parents().get(b).isEmpty()) {
        ready.add(tables.get(sccMembers.get(b).get(0)));
      }
    }
    List<List<Integer>> order = new ArrayList<>(batchCount);
    Set<Integer> processed = new HashSet<>();

    while (!ready.isEmpty()) {
      int batch = batchByName.get(ready.pollFirst());
      if (!processed.add(batch)) {
        continue;
      }
      order.add(sccMembers.get(batch));
      for (int childBatch : batchEdges.children().get(batch)) {
        Set<Integer> parents = batchEdges.parents().get(childBatch);
        parents.remove(batch);
        if (parents.isEmpty() && !processed.contains(childBatch)) {
          ready.add(tables.get(sccMembers.get(childBatch).get(0)));
        }
      }
    }
    return order;
  }

  private record FkEdge(
      String child, String parent, String constraintName, boolean deferrable, String definition) {}

  private record BatchEdges(List<Set<Integer>> parents, List<Set<Integer>> children) {}

  record FkTopoPlan(List<String> insertOrder, List<FkCycleBatch> cycleBatches) {}
}
