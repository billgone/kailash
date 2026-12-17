<!--

    Copyright (c) 2026 Yiting Qiang
    SPDX-License-Identifier: BUSL-1.1

-->
<template>
  <main class="content">
    <div class="toolbar">
      <h1>{{ $t("nav.usage") }}</h1>
      <span v-if="isRoot" class="count">{{ $t("common.count", { n: pageData.page.totalElements }) }}</span>
      <div class="spacer" />

      <template v-if="isRoot">
        <a-input-search
          v-model="ownerInput"
          size="small"
          :placeholder="$t('usage.searchPlaceholder')"
          style="width: 220px"
          allow-clear
          data-testid="usage-owner-search"
          @search="reloadRoot"
          @clear="reloadRoot"
        />
        <a-button size="small" data-testid="usage-refresh" @click="reloadRoot">
          <template #icon><icon-refresh /></template>
          {{ $t("common.refresh") }}
        </a-button>
      </template>
    </div>

    <template v-if="!isRoot">
      <a-card v-if="selfRow !== null" class="usage-card" data-testid="usage-self-card">
        <div class="self-head">
          <span class="self-name">{{ selfRow.username || selfRow.ownerUserId }}</span>
          <span class="mono muted">userId: {{ selfRow.ownerUserId }}</span>
        </div>
        <div class="metric-grid">
          <div class="metric">
            <span class="label">{{ $t("usage.columns.acquireCount") }}</span>
            <span class="value mono">{{ selfRow.acquireCount }}</span>
          </div>
          <div class="metric">
            <span class="label">{{ $t("usage.columns.acquireFailureCount") }}</span>
            <span class="value mono">{{ selfRow.acquireFailureCount }}</span>
          </div>
          <div class="metric">
            <span class="label">{{ $t("usage.columns.releaseCount") }}</span>
            <span class="value mono">{{ selfRow.releaseCount }}</span>
          </div>
          <div class="metric">
            <span class="label">{{ $t("usage.columns.avgLifetime") }}</span>
            <span class="value mono">{{ formatDuration(selfRow.avgLifetimeMs) }}</span>
          </div>
          <div class="metric">
            <span class="label">{{ $t("usage.columns.maxLifetime") }}</span>
            <span class="value mono">{{ formatDuration(selfRow.maxLifetimeMs) }}</span>
          </div>
          <div class="metric">
            <span class="label">{{ $t("usage.columns.totalLifetime") }}</span>
            <span class="value mono">{{ formatDuration(selfRow.totalLifetimeMs) }}</span>
          </div>
          <div class="metric">
            <span class="label">{{ $t("usage.columns.snapshotCount") }}</span>
            <span class="value mono">{{ selfRow.snapshotCount }}</span>
          </div>
          <div class="metric">
            <span class="label">{{ $t("usage.columns.snapshotBytes") }}</span>
            <span class="value mono">{{ dashIfNull(selfRow.snapshotBytesTotal) }}</span>
          </div>
        </div>
        <div class="latest" data-testid="usage-latest-hour">
          <span class="label">{{ $t("usage.latestHour") }}</span>
          <template v-if="selfRow.latestHour !== null">
            <span class="mono">{{ formatMinute(selfRow.latestHour.hourBucket) }}</span>
            <span v-for="item in selfRow.latestHour.categories" :key="item.category" class="mono latest-item">
              {{ item.category }}: {{ dashIfNull(item.docCountLastSum) }}
            </span>
          </template>
          <span v-else class="muted">{{ $t("usage.noLatestHour") }}</span>
        </div>
      </a-card>
      <a-empty v-else-if="!loadingSelf" :description="$t('usage.empty')" />

      <a-card class="trend-card" :title="$t('usage.trendTitle')" data-testid="usage-trend-card">
        <LineChartCard
          v-if="trendSeries.length > 0"
          :x-labels="trendXLabels"
          :series="trendSeries"
          :aria-label="$t('usage.trendTitle')"
        />
        <a-empty v-else-if="!loadingTrend" :description="$t('usage.noTrend')" />
      </a-card>
    </template>

    <template v-else>
      <a-table
        :columns="columns"
        :data="pageData.content"
        size="small"
        :pagination="false"
        :bordered="false"
        :loading="loadingRows"
        row-key="ownerUserId"
        :expandable="{}"
        @expand="onRowExpand"
      >
        <template #empty>
          <a-empty :description="$t('usage.empty')" />
        </template>
        <template #usernameCell="{ record }">
          <span>{{ record.username || "—" }}</span>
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
        <template #snapshotBytesCell="{ record }">
          <span class="mono">{{ dashIfNull(record.snapshotBytesTotal) }}</span>
        </template>
        <template #expand-row="{ record }">
          <div class="drill">
            <LineChartCard
              v-if="drillSeries(record.ownerUserId).length > 0"
              :x-labels="drillXLabels(record.ownerUserId)"
              :series="drillSeries(record.ownerUserId)"
              :aria-label="$t('usage.trendTitle')"
            />
            <a-spin v-else-if="drillTrend(record.ownerUserId) === undefined" :size="18" />
            <a-empty v-else :description="$t('usage.noTrend')" />
          </div>
        </template>
      </a-table>
      <div class="pager">
        <a-pagination
          :total="pageData.page.totalElements"
          :current="page"
          :page-size="pageSize"
          :page-size-options="[10, 20, 50]"
          size="small"
          show-total
          show-page-size
          @change="onPageChange"
          @page-size-change="onPageSizeChange"
        />
      </div>
    </template>
  </main>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from "vue";
import { useI18n } from "vue-i18n";
import { IconRefresh } from "@arco-design/web-vue/es/icon";
import type { TableColumnData, TableData } from "@arco-design/web-vue";
import LineChartCard from "../components/LineChartCard.vue";
import { api, notifyApiError } from "../api/client";
import { toSlotStatsHourlyPage, toUsageSummaryPage } from "../api/mappers";
import { useAuthStore } from "../stores/auth";
import { aggregateHourlyTrend, type HourlyRollupRow, type HourlyTrend, type TrendSeries } from "../lib/usageTrend";
import type { PageView, UsageSummaryRow } from "../lib/types";

const HOURLY_PAGE_SIZE = 100;

const HOURLY_PAGE_HARD_CAP = 200;
const HOURLY_SORT = "hourBucket,desc";

const { t } = useI18n();
const authStore = useAuthStore();
const isRoot = computed(() => authStore.isRoot);

async function fetchAllHourly(owner: string | undefined): Promise<HourlyRollupRow[]> {
  const rows: HourlyRollupRow[] = [];
  let page = 0;
  for (;;) {
    const model = await api.slotStats.listHourly({
      owner,
      page,
      size: HOURLY_PAGE_SIZE,
      sort: HOURLY_SORT,
    });
    const mapped = toSlotStatsHourlyPage(model);
    rows.push(...mapped.content);

    if (mapped.content.length === 0 || rows.length >= mapped.page.totalElements || page >= HOURLY_PAGE_HARD_CAP) {
      break;
    }
    page = mapped.page.number;
  }
  return rows;
}

function formatHourLabel(iso: string): string {
  return iso.slice(5, 13).replace("T", " ");
}

function formatMinute(iso: string): string {
  return iso.slice(0, 16).replace("T", " ");
}
function dashIfNull(value: number | null): string {
  return value === null ? "—" : String(value);
}
function formatDuration(ms: number): string {
  if (ms < 1000) return `${ms}ms`;
  if (ms < 60000) return `${(ms / 1000).toFixed(1)}s`;
  if (ms < 3600000) return `${(ms / 60000).toFixed(1)}min`;
  return `${(ms / 3600000).toFixed(1)}h`;
}

const selfRow = ref<UsageSummaryRow | null>(null);
const loadingSelf = ref(false);
let selfSeq = 0;

const trend = ref<HourlyTrend | null>(null);
const loadingTrend = ref(false);
let trendSeq = 0;

const trendXLabels = computed(() =>
  trend.value === null ? [] : trend.value.xLabels.map(formatHourLabel),
);
const trendSeries = computed<TrendSeries[]>(() =>
  trend.value === null ? [] : trend.value.lastSumSeries,
);

async function loadSelf(): Promise<void> {
  const seq = ++selfSeq;
  loadingSelf.value = true;
  try {
    const model = await api.usage.usageSummary({ page: 0, size: 1 });
    if (seq === selfSeq) {
      selfRow.value = toUsageSummaryPage(model).content[0] ?? null;
    }
  } catch (e) {
    if (seq === selfSeq) {
      await notifyApiError(e);
    }
  } finally {
    if (seq === selfSeq) {
      loadingSelf.value = false;
    }
  }
}

async function loadSelfTrend(): Promise<void> {
  const seq = ++trendSeq;
  loadingTrend.value = true;
  try {

    const rows = await fetchAllHourly(undefined);
    if (seq === trendSeq) {
      trend.value = aggregateHourlyTrend(rows);
    }
  } catch (e) {
    if (seq === trendSeq) {
      trend.value = null;
      await notifyApiError(e);
    }
  } finally {
    if (seq === trendSeq) {
      loadingTrend.value = false;
    }
  }
}

const pageData = ref<PageView<UsageSummaryRow>>({
  content: [],
  page: { number: 1, size: 20, totalElements: 0, totalPages: 0 },
});
const loadingRows = ref(false);
const ownerInput = ref("");
const ownerQuery = ref("");
const page = ref(1);
const pageSize = ref(20);
let rowsSeq = 0;

async function loadRows(): Promise<void> {
  const seq = ++rowsSeq;
  loadingRows.value = true;
  try {
    const model = await api.usage.usageSummary({
      owner: ownerQuery.value !== "" ? ownerQuery.value : undefined,
      page: page.value - 1,
      size: pageSize.value,
    });
    if (seq === rowsSeq) {
      pageData.value = toUsageSummaryPage(model);
    }
  } catch (e) {
    if (seq === rowsSeq) {
      await notifyApiError(e);
    }
  } finally {
    if (seq === rowsSeq) {
      loadingRows.value = false;
    }
  }
}

watch([ownerQuery, page, pageSize], () => {
  void loadRows();
});

function reloadRoot(): void {
  const next = ownerInput.value.trim();
  if (next !== ownerQuery.value) {
    ownerQuery.value = next;
    page.value = 1;
  } else if (page.value !== 1) {
    page.value = 1;
  } else {
    void loadRows();
  }
}

function onPageChange(next: number): void {
  page.value = next;
}

function onPageSizeChange(next: number): void {
  pageSize.value = next;
  page.value = 1;
}

const trendByOwner = ref<Record<string, HourlyTrend | null>>({});
let drillSeq = 0;

function drillTrend(owner: string): HourlyTrend | null | undefined {
  return trendByOwner.value[owner];
}
function drillXLabels(owner: string): string[] {
  const drill = drillTrend(owner);
  return drill === undefined || drill === null ? [] : drill.xLabels.map(formatHourLabel);
}
function drillSeries(owner: string): TrendSeries[] {
  const drill = drillTrend(owner);
  return drill === undefined || drill === null ? [] : drill.lastSumSeries;
}

function onRowExpand(_rowKey: string | number, record: TableData): void {
  const owner = typeof record.ownerUserId === "string" ? record.ownerUserId : "";
  if (owner === "" || trendByOwner.value[owner] !== undefined) {
    return;
  }
  const seq = ++drillSeq;
  void (async () => {
    try {
      const rows = await fetchAllHourly(owner);
      if (seq === drillSeq) {
        trendByOwner.value = { ...trendByOwner.value, [owner]: aggregateHourlyTrend(rows) };
      }
    } catch (e) {
      if (seq === drillSeq) {
        trendByOwner.value = { ...trendByOwner.value, [owner]: null };
        await notifyApiError(e);
      }
    }
  })();
}

onMounted(() => {
  if (authStore.isRoot) {
    void loadRows();
  } else {
    void loadSelf();
    void loadSelfTrend();
  }
});

const columns = computed<TableColumnData[]>(() => [
  { title: t("usage.columns.owner"), dataIndex: "ownerUserId", width: 110 },
  { title: t("usage.columns.username"), dataIndex: "username", slotName: "usernameCell", width: 120 },
  { title: t("usage.columns.acquireCount"), dataIndex: "acquireCount", width: 90 },
  { title: t("usage.columns.acquireFailureCount"), dataIndex: "acquireFailureCount", width: 110 },
  { title: t("usage.columns.releaseCount"), dataIndex: "releaseCount", width: 90 },
  { title: t("usage.columns.avgLifetime"), slotName: "avgLifetime", width: 100 },
  { title: t("usage.columns.maxLifetime"), slotName: "maxLifetime", width: 100 },
  { title: t("usage.columns.totalLifetime"), slotName: "totalLifetime", width: 100 },
  { title: t("usage.columns.snapshotCount"), dataIndex: "snapshotCount", width: 90 },
  { title: t("usage.columns.snapshotBytes"), slotName: "snapshotBytesCell", width: 130 },
]);
</script>

<style scoped>
.content {
  position: relative;
  z-index: 1;
  padding: 16px 20px;
}
.toolbar {
  display: flex;
  align-items: center;
  margin-bottom: 12px;
  gap: 10px;
}
.toolbar h1 {
  font-size: 15px;
  font-weight: 600;
}
.count {
  font-size: 12px;
  color: var(--color-text-2);
}
.spacer {
  flex: 1;
}
.usage-card {
  margin-bottom: 12px;
}
.self-head {
  display: flex;
  align-items: baseline;
  gap: 12px;
  margin-bottom: 12px;
}
.self-name {
  font-size: 15px;
  font-weight: 600;
}
.metric-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(150px, 1fr));
  gap: 10px 16px;
  margin-bottom: 12px;
}
.metric {
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.metric .label {
  font-size: 12px;
  color: var(--color-text-3);
}
.metric .value {
  font-size: 14px;
}
.latest {
  display: flex;
  align-items: baseline;
  gap: 12px;
  flex-wrap: wrap;
}
.latest .label {
  font-size: 12px;
  color: var(--color-text-3);
}
.latest-item {
  margin-right: 8px;
}
.trend-card {
  margin-bottom: 12px;
}
.drill {
  padding: 8px 12px;
}
.mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12px;
}
.muted {
  color: var(--color-text-3);
}
.pager {
  display: flex;
  justify-content: flex-end;
  padding-top: 10px;
}
:deep(.arco-table-th) {
  white-space: nowrap;
}
</style>
