<!--

    Copyright (c) 2026 Yiting Qiang
    SPDX-License-Identifier: BUSL-1.1

-->
<template>
  <div class="audit-stats">

    <div class="toolbar">
      <a-select
        v-model="groupBy"
        size="small"
        :placeholder="$t('audit.stats.groupBy')"
        style="width: 180px"
        :options="groupByOptions"
      />
      <a-select
        v-model="granularity"
        size="small"
        :placeholder="$t('audit.stats.granularity')"
        style="width: 140px"
        :options="granularityOptions"
      />
      <a-range-picker
        v-model="timeRange"
        size="small"
        style="width: 260px"
        :placeholder="[$t('audit.filters.from'), $t('audit.filters.to')]"
      />
      <a-button size="small" @click="loadStats">
        <template #icon><icon-refresh /></template>
        {{ $t('common.refresh') }}
      </a-button>
    </div>

    <a-table
      :columns="columns"
      :data="statsData"
      size="small"
      :bordered="false"
      :loading="loading"
      :expandable="{}"
      row-key="key"
    >
      <template #empty>
        <a-empty :description="$t('audit.stats.empty')" />
      </template>
      <template #key="{ record }">
        <span class="mono">{{ record.key }}</span>
      </template>
      <template #acquireCount="{ record }">
        <span class="mono">{{ record.acquireCount ?? 0 }}</span>
      </template>
      <template #acquireFailureCount="{ record }">
        <span class="mono muted">{{ record.acquireFailureCount ?? 0 }}</span>
      </template>
      <template #releaseCount="{ record }">
        <span class="mono">{{ record.releaseCount ?? 0 }}</span>
      </template>
      <template #avgLifetime="{ record }">
        <span class="mono">{{ formatDuration(record.avgLifetimeMs) }}</span>
      </template>
      <template #maxLifetime="{ record }">
        <span class="mono">{{ formatDuration(record.maxLifetimeMs) }}</span>
      </template>
      <template #totalLifetime="{ record }">
        <span class="mono">{{ formatDuration(record.totalLifetimeMs) }}</span>
      </template>
      <template #buckets="{ record }">
        <a-table
          :columns="bucketColumns"
          :data="record.buckets ?? []"
          size="mini"
          :pagination="false"
          row-key="bucketStart"
        >
          <template #bucketStart="{ record }">
            <span class="mono">{{ record.bucketStart }}</span>
          </template>
          <template #acquireCount="{ record }">
            <span class="mono">{{ record.acquireCount ?? 0 }}</span>
          </template>
          <template #acquireFailureCount="{ record }">
            <span class="mono muted">{{ record.acquireFailureCount ?? 0 }}</span>
          </template>
          <template #releaseCount="{ record }">
            <span class="mono">{{ record.releaseCount ?? 0 }}</span>
          </template>
          <template #avgLifetime="{ record }">
            <span class="mono">{{ formatDuration(record.avgLifetimeMs) }}</span>
          </template>
          <template #maxLifetime="{ record }">
            <span class="mono">{{ formatDuration(record.maxLifetimeMs) }}</span>
          </template>
          <template #totalLifetime="{ record }">
            <span class="mono">{{ formatDuration(record.totalLifetimeMs) }}</span>
          </template>
        </a-table>
      </template>
    </a-table>
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from "vue";
import { useI18n } from "vue-i18n";
import { IconRefresh } from "@arco-design/web-vue/es/icon";
import type { TableColumnData } from "@arco-design/web-vue";
import { api, notifyApiError } from "../api/client";
import type { AuditStatsGroup, AuditStatsResult } from "kailash-client-ts";

const { t } = useI18n();

const statsData = ref<AuditStatsGroup[]>([]);
const loading = ref(false);

const groupBy = ref<"category" | "callerApp" | "callerRun" | "operator" | "tenantId" | "agentId">("category");
const granularity = ref<"" | "HOUR" | "DAY">("");
const timeRange = ref<[Date, Date] | undefined>(undefined);

const groupByOptions = [
  { label: t('audit.stats.groupByOptions.category'), value: 'category' },
  { label: t('audit.stats.groupByOptions.callerApp'), value: 'callerApp' },
  { label: t('audit.stats.groupByOptions.callerRun'), value: 'callerRun' },
  { label: t('audit.stats.groupByOptions.operator'), value: 'operator' },
  { label: t('audit.stats.groupByOptions.tenantId'), value: 'tenantId' },
  { label: t('audit.stats.groupByOptions.agentId'), value: 'agentId' },
];

const granularityOptions = [
  { label: t('audit.stats.granularityOptions.all'), value: '' },
  { label: t('audit.stats.granularityOptions.hour'), value: 'HOUR' },
  { label: t('audit.stats.granularityOptions.day'), value: 'DAY' },
];

async function loadStats(): Promise<void> {
  loading.value = true;
  try {
    const result: AuditStatsResult = await api.audit.auditStats({
      groupBy: groupBy.value,
      from: timeRange.value?.[0],
      to: timeRange.value?.[1],
      granularity: granularity.value || undefined,
    });
    statsData.value = result.groups ?? [];
  } catch (e) {
    await notifyApiError(e);
  } finally {
    loading.value = false;
  }
}

const columns = computed<TableColumnData[]>(() => [
  { title: t('audit.stats.columns.key'), slotName: 'key', width: 200 },
  { title: t('audit.stats.columns.acquireCount'), slotName: 'acquireCount', width: 100 },
  { title: t('audit.stats.columns.acquireFailureCount'), slotName: 'acquireFailureCount', width: 120 },
  { title: t('audit.stats.columns.releaseCount'), slotName: 'releaseCount', width: 100 },
  { title: t('audit.stats.columns.avgLifetime'), slotName: 'avgLifetime', width: 100 },
  { title: t('audit.stats.columns.maxLifetime'), slotName: 'maxLifetime', width: 100 },
  { title: t('audit.stats.columns.totalLifetime'), slotName: 'totalLifetime', width: 120 },
]);

const bucketColumns = computed<TableColumnData[]>(() => [
  { title: t('audit.stats.columns.bucketStart'), dataIndex: 'bucketStart', width: 160 },
  { title: t('audit.stats.columns.acquireCount'), dataIndex: 'acquireCount', width: 80 },
  { title: t('audit.stats.columns.acquireFailureCount'), dataIndex: 'acquireFailureCount', width: 100 },
  { title: t('audit.stats.columns.releaseCount'), dataIndex: 'releaseCount', width: 80 },
  { title: t('audit.stats.columns.avgLifetime'), dataIndex: 'avgLifetimeMs', width: 80 },
  { title: t('audit.stats.columns.maxLifetime'), dataIndex: 'maxLifetimeMs', width: 80 },
  { title: t('audit.stats.columns.totalLifetime'), dataIndex: 'totalLifetimeMs', width: 100 },
]);

function formatDuration(ms: number | undefined): string {
  if (ms === undefined || ms === null) return "-";
  if (ms < 1000) return `${ms}ms`;
  if (ms < 60000) return `${(ms / 1000).toFixed(1)}s`;
  if (ms < 3600000) return `${(ms / 60000).toFixed(1)}min`;
  return `${(ms / 3600000).toFixed(1)}h`;
}
</script>

<style scoped>
.toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 12px;
  flex-wrap: wrap;
}
.mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12px;
}
.muted {
  color: var(--color-text-3);
}
:deep(.arco-table-th) {
  white-space: nowrap;
}
</style>
