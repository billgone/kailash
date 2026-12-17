<!--

    Copyright (c) 2026 Yiting Qiang
    SPDX-License-Identifier: BUSL-1.1

-->
<template>
  <div class="audit-events">

    <div class="toolbar">
      <FilterTagGroup
        v-model="selEventTypes"
        :label="$t('audit.filters.eventType')"
        :options="eventTypeOptions"
      />
      <FilterTagGroup
        v-model="selOutcomes"
        :label="$t('audit.filters.outcome')"
        :options="outcomeOptions"
      />
      <FilterTagGroup
        v-model="selTriggerSources"
        :label="$t('audit.filters.triggerSource')"
        :options="triggerSourceOptions"
      />
      <FilterTagGroup
        v-model="selCategories"
        :label="$t('audit.filters.category')"
        :options="categoryOptions"
      />
      <a-divider direction="vertical" />
      <a-input-search
        v-model="qInput"
        size="small"
        :placeholder="$t('audit.filters.slotId')"
        style="width: 200px"
        allow-clear
      />
      <a-range-picker
        v-model="timeRange"
        size="small"
        style="width: 260px"
        :placeholder="[$t('audit.filters.from'), $t('audit.filters.to')]"
      />
      <a-button size="small" @click="resetFilters">{{ $t('common.reset') }}</a-button>
      <div class="spacer" />
      <a-button size="small" @click="exportData">
        <template #icon><icon-download /></template>
        {{ $t('audit.actions.export') }}
      </a-button>
      <a-popconfirm
        :content="$t('audit.actions.purgeConfirm')"
        type="warning"
        :ok-text="$t('common.confirm')"
        :cancel-text="$t('common.cancel')"
        @ok="purgeData"
      >
        <a-button size="small" status="danger">
          <template #icon><icon-delete /></template>
          {{ $t('audit.actions.purge') }}
        </a-button>
      </a-popconfirm>
    </div>

    <a-table
      :columns="columns"
      :data="pageData.content"
      size="small"
      :pagination="false"
      :bordered="false"
      :loading="loading"
      :expandable="{}"
      row-key="id"
      @sorter-change="onSorterChange"
    >
      <template #empty>
        <a-empty :description="$t('audit.empty')" />
      </template>
      <template #occurredAt="{ record }">
        <a-tooltip :content="isoOrDash(record.occurredAt)">
          <span class="mono">{{ relativeTime(record.occurredAt) }}</span>
        </a-tooltip>
      </template>
      <template #eventType="{ record }">
        <a-tag :color="eventTypeColor(record.eventType)" size="small">{{ record.eventType }}</a-tag>
      </template>
      <template #slotId="{ record }">
        <router-link
          v-if="record.slotId"
          class="cell-link"
          :to="{ path: '/audit', query: { slotId: record.slotId } }"
        >
          {{ record.slotId }}
        </router-link>
        <span v-else class="muted">-</span>
      </template>
      <template #caller="{ record }">
        <div class="caller-cell">
          <span class="mono">{{ record.callerApp || "-" }}</span>
          <span class="mono muted">{{ record.callerRun || "-" }}</span>
        </div>
      </template>
      <template #category="{ record }">
        <span>{{ record.category || "-" }}</span>
      </template>
      <template #operator="{ record }">
        <span>{{ record.operator || "-" }}</span>
      </template>
      <template #triggerSource="{ record }">
        <span>{{ record.triggerSource || "-" }}</span>
      </template>
      <template #outcome="{ record }">
        <a-tag
          :color="record.outcome === 'SUCCESS' ? 'green' : 'red'"
          size="small"
        >
          {{ record.outcome }}
        </a-tag>
      </template>
      <template #duration="{ record }">
        <span class="mono">{{ formatDuration(record.durationMs) }}</span>
      </template>
      <template #lifetime="{ record }">
        <span class="mono">{{ formatDuration(record.slotLifetimeMs) }}</span>
      </template>
      <template #expandedRow="{ record }">
        <div v-if="record.detail" class="detail-json">
          <pre>{{ JSON.stringify(record.detail, null, 2) }}</pre>
        </div>
        <a-empty v-else :description="$t('audit.noDetail')" />
      </template>
    </a-table>

    <div class="pager">
      <a-pagination
        :total="pageData.page.totalElements"
        :current="page"
        :page-size="pageSize"
        :page-size-options="[10, 20, 50, 100]"
        size="small"
        show-total
        show-page-size
        @change="onPageChange"
        @page-size-change="onPageSizeChange"
      />
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from "vue";
import { useI18n } from "vue-i18n";
import { Message } from "@arco-design/web-vue";
import { IconDownload, IconDelete } from "@arco-design/web-vue/es/icon";
import type { TableColumnData } from "@arco-design/web-vue";
import FilterTagGroup, { type FilterOption } from "../components/FilterTagGroup.vue";
import { api, notifyApiError } from "../api/client";
import { toViewCategory } from "../api/mappers";
import type { AuditEventView } from "kailash-client-ts";
import type { CategoryView, PageView } from "../lib/types";
import { debounce } from "../lib/debounce";

const { t } = useI18n();

const pageData = ref<PageView<AuditEventView>>({
  content: [],
  page: { number: 1, size: 20, totalElements: 0, totalPages: 0 },
});
const loading = ref(false);

const selEventTypes = ref<string[]>([]);
const selOutcomes = ref<string[]>([]);
const selTriggerSources = ref<string[]>([]);
const selCategories = ref<string[]>([]);
const qInput = ref("");
const q = ref("");
const timeRange = ref<[Date, Date] | undefined>(undefined);

const page = ref(1);
const pageSize = ref(20);
const sortField = ref("occurredAt");
const sortAsc = ref(false);

const eventTypeOptions: FilterOption[] = [
  { value: "ACQUIRE" },
  { value: "PROVISION" },
  { value: "RELEASE" },
  { value: "SNAPSHOT_CREATE" },
  { value: "SNAPSHOT_RESTORE" },
  { value: "CATEGORY_ENABLE" },
  { value: "CATEGORY_DISABLE" },
  { value: "INSTANCE_REGISTER" },
  { value: "INSTANCE_DEREGISTER" },
  { value: "INSTANCE_HEALTH_CHANGE" },
  { value: "AGENT_DOWN" },
  { value: "AGENT_UP" },
  { value: "AGENT_DOWN_ALERT" },
  { value: "AGENT_COMPENSATION_FAILED" },
  { value: "AGENT_OPERATION_STUCK" },
  { value: "AUDIT_PURGE" },
  { value: "AUDIT_EXPORT" },
];

const outcomeOptions: FilterOption[] = [
  { value: "SUCCESS", color: "green" },
  { value: "FAILURE", color: "red" },
];

const triggerSourceOptions: FilterOption[] = [
  { value: "API" },
  { value: "SWEEPER" },
];

const categories = ref<CategoryView[]>([]);
const categoryOptions = computed<FilterOption[]>(() =>
  categories.value.map((c) => ({ value: c.category })),
);

async function loadCategories(): Promise<void> {
  try {
    categories.value = (await api.categories.listCategories()).map(toViewCategory);
  } catch (e) {
    await notifyApiError(e);
  }
}

let fetchSeq = 0;
async function loadEvents(): Promise<void> {
  const seq = ++fetchSeq;
  loading.value = true;
  try {
    const model = await api.audit.auditEvents({
      slotId: q.value || undefined,
      callerApp: undefined,
      callerRun: undefined,
      category: selCategories.value.length > 0 ? selCategories.value.join(",") : undefined,
      operator: undefined,
      eventType: selEventTypes.value.length > 0 ? selEventTypes.value.join(",") : undefined,
      outcome: selOutcomes.value.length > 0 ? selOutcomes.value.join(",") : undefined,
      triggerSource: selTriggerSources.value.length > 0 ? selTriggerSources.value.join(",") : undefined,
      from: timeRange.value?.[0],
      to: timeRange.value?.[1],
      page: page.value - 1,
      size: pageSize.value,
      sort: `${sortField.value},${sortAsc.value ? "asc" : "desc"}`,
    });
    if (seq === fetchSeq) {
      pageData.value = {
        content: model.items ?? [],
        page: {
          number: (model.page ?? 0) + 1,
          size: model.size ?? 20,
          totalElements: model.total ?? 0,
          totalPages: 1,
        },
      };
    }
  } catch (e) {
    if (seq === fetchSeq) {
      await notifyApiError(e);
    }
  } finally {
    if (seq === fetchSeq) {
      loading.value = false;
    }
  }
}

watch(
  [q, selEventTypes, selOutcomes, selTriggerSources, selCategories, timeRange, page, pageSize, sortField, sortAsc],
  () => {
    void loadEvents();
  },
);

onMounted(() => {
  void loadEvents();
  void loadCategories();
});

const debouncedSearch = debounce((value: string) => {
  q.value = value;
}, 300);
watch(qInput, (value) => debouncedSearch(value));

function onSorterChange(dataIndex: string, direction: string): void {
  if (direction === "") {
    sortField.value = "occurredAt";
    sortAsc.value = false;
  } else {
    sortField.value = dataIndex;
    sortAsc.value = direction === "ascend";
  }
}

function onPageChange(next: number): void {
  page.value = next;
}
function onPageSizeChange(next: number): void {
  pageSize.value = next;
  page.value = 1;
}

function resetFilters(): void {
  selEventTypes.value = [];
  selOutcomes.value = [];
  selTriggerSources.value = [];
  selCategories.value = [];
  qInput.value = "";
  q.value = "";
  timeRange.value = undefined;
  sortField.value = "occurredAt";
  sortAsc.value = false;
  page.value = 1;
}

async function exportData(): Promise<void> {
  try {
    const response = await api.audit.auditEventsExportRaw({
      slotId: q.value || undefined,
      callerApp: undefined,
      callerRun: undefined,
      operator: undefined,
      category: selCategories.value.length > 0 ? selCategories.value.join(",") : undefined,
      eventType: selEventTypes.value.length > 0 ? selEventTypes.value.join(",") : undefined,
      outcome: selOutcomes.value.length > 0 ? selOutcomes.value.join(",") : undefined,
      triggerSource: selTriggerSources.value.length > 0 ? selTriggerSources.value.join(",") : undefined,
      from: timeRange.value?.[0],
      to: timeRange.value?.[1],
    });
    const blob = await response.raw.blob();
    const url = window.URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `audit-events-${new Date().toISOString()}.jsonl`;
    a.click();
    window.URL.revokeObjectURL(url);
  } catch (e) {
    await notifyApiError(e);
  }
}

async function purgeData(): Promise<void> {
  const before = new Date(Date.now() - 365 * 24 * 60 * 60 * 1000);
  try {
    const deleted = await api.audit.auditPurge({ before });
    Message.success(t('audit.purgeDone', { count: deleted }));
    await loadEvents();
  } catch (e) {
    await notifyApiError(e);
  }
}

const columns = computed<TableColumnData[]>(() => {
  const sortOrder = (field: string): "ascend" | "descend" | undefined =>
    sortField.value === field ? (sortAsc.value ? "ascend" : "descend") : undefined;
  return [
    { title: t('audit.columns.occurredAt'), dataIndex: 'occurredAt', slotName: 'occurredAt', width: 180, sortable: { sortDirections: ['ascend', 'descend'] }, sortOrder: sortOrder('occurredAt') },
    { title: t('audit.columns.eventType'), dataIndex: 'eventType', slotName: 'eventType', width: 160, sortable: { sortDirections: ['ascend', 'descend'] }, sortOrder: sortOrder('eventType') },
    { title: t('audit.columns.slotId'), dataIndex: 'slotId', slotName: 'slotId', width: 200, ellipsis: true },
    { title: t('audit.columns.caller'), slotName: 'caller', width: 220, ellipsis: true },
    { title: t('audit.columns.category'), dataIndex: 'category', slotName: 'category', width: 120, sortable: { sortDirections: ['ascend', 'descend'] }, sortOrder: sortOrder('category') },
    { title: t('audit.columns.operator'), dataIndex: 'operator', slotName: 'operator', width: 100 },
    { title: t('audit.columns.triggerSource'), dataIndex: 'triggerSource', slotName: 'triggerSource', width: 120 },
    { title: t('audit.columns.outcome'), dataIndex: 'outcome', slotName: 'outcome', width: 100, sortable: { sortDirections: ['ascend', 'descend'] }, sortOrder: sortOrder('outcome') },
    { title: t('audit.columns.duration'), dataIndex: 'durationMs', slotName: 'duration', width: 100, sortable: { sortDirections: ['ascend', 'descend'] }, sortOrder: sortOrder('durationMs') },
    { title: t('audit.columns.lifetime'), dataIndex: 'slotLifetimeMs', slotName: 'lifetime', width: 100, sortable: { sortDirections: ['ascend', 'descend'] }, sortOrder: sortOrder('slotLifetimeMs') },
  ];
});

function isoOrDash(d: Date | string | undefined): string {
  return d === undefined ? "-" : new Date(d).toISOString();
}

function relativeTime(d: Date | string | undefined): string {
  if (d === undefined) return "-";
  const date = new Date(d);
  const now = Date.now();
  const diff = now - date.getTime();
  const seconds = Math.floor(diff / 1000);
  if (seconds < 60) return `${seconds}s ago`;
  const minutes = Math.floor(seconds / 60);
  if (minutes < 60) return `${minutes}m ago`;
  const hours = Math.floor(minutes / 60);
  if (hours < 24) return `${hours}h ago`;
  const days = Math.floor(hours / 24);
  return `${days}d ago`;
}

function formatDuration(ms: number | undefined): string {
  if (ms === undefined || ms === null) return "-";
  if (ms < 1000) return `${ms}ms`;
  if (ms < 60000) return `${(ms / 1000).toFixed(1)}s`;
  if (ms < 3600000) return `${(ms / 60000).toFixed(1)}min`;
  return `${(ms / 3600000).toFixed(1)}h`;
}

function eventTypeColor(eventType: string | undefined): string {
  if (eventType === undefined) return "gray";
  if (eventType.startsWith("ACQUIRE")) return "arcoblue";
  if (eventType.startsWith("RELEASE")) return "orange";
  if (eventType.startsWith("PROVISION")) return "purple";
  if (eventType.startsWith("SNAPSHOT")) return "cyan";
  if (eventType.startsWith("CATEGORY")) return "magenta";
  if (eventType.startsWith("INSTANCE")) return "lime";
  return "gray";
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
.spacer {
  flex: 1;
}
.mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12px;
}
.muted {
  color: var(--color-text-3);
}
.caller-cell {
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.detail-json {
  background: var(--color-fill-1);
  border: 1px solid var(--color-border-1);
  border-radius: 4px;
  padding: 10px;
  max-height: 300px;
  overflow: auto;
}
.detail-json pre {
  margin: 0;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12px;
  white-space: pre-wrap;
  word-break: break-all;
}
.pager {
  display: flex;
  justify-content: flex-end;
  padding-top: 10px;
}
.cell-link {
  color: var(--color-text-1);
  text-decoration: none;
}
.cell-link:hover {
  color: rgb(var(--primary-6));
  text-decoration: underline;
}
:deep(.arco-table-th) {
  white-space: nowrap;
}
</style>
