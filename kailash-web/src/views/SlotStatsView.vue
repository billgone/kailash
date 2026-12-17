<!--

    Copyright (c) 2026 Yiting Qiang
    SPDX-License-Identifier: BUSL-1.1

-->
<template>
  <main class="content">
    <div class="toolbar">
      <h1>{{ $t("nav.slotStats") }}</h1>
      <span class="count">{{ $t("common.count", { n: pageData.page.totalElements }) }}</span>
      <div class="spacer" />
      <a-button size="small" @click="reset">⟲ {{ $t("common.reset") }}</a-button>
    </div>

    <a-tabs :active-key="activeTab" size="small" @change="onTabChange">
      <a-tab-pane key="samples" :title="$t('slotStats.tabs.samples')" />
      <a-tab-pane key="hourly" :title="$t('slotStats.tabs.hourly')" />
    </a-tabs>

    <div class="filters">
      <a-input
        v-if="activeTab === 'samples'"
        v-model="slotIdInput"
        size="small"
        :placeholder="$t('slotStats.filters.slotId')"
        style="width: 200px"
        allow-clear
        data-testid="slot-stats-filter-slot-id"
      />
      <a-input
        v-model="categoryInput"
        size="small"
        :placeholder="$t('slotStats.filters.category')"
        style="width: 160px"
        allow-clear
        data-testid="slot-stats-filter-category"
      />

      <a-input
        v-if="authStore.isRoot"
        v-model="ownerInput"
        size="small"
        :placeholder="$t('slotStats.filters.owner')"
        style="width: 160px"
        allow-clear
        data-testid="slot-stats-filter-owner"
      />
      <a-range-picker
        v-model="timeRange"
        size="small"
        style="width: 260px"
        :placeholder="[$t('slotStats.filters.from'), $t('slotStats.filters.to')]"
      />
    </div>

    <a-table
      :columns="columns"
      :data="tableData"
      size="small"
      :pagination="false"
      :bordered="false"
      :loading="loading"
      row-key="key"
    >
      <template #empty>
        <a-empty :description="emptyText" />
      </template>
      <template #slotIdCell="{ record }">
        <span class="mono">{{ record.slotId }}</span>
      </template>
      <template #ownerCell="{ record }">
        <span class="mono">{{ record.owner || "—" }}</span>
      </template>
      <template #agentIdCell="{ record }">
        <span class="mono">{{ record.agentId || "—" }}</span>
      </template>
      <template #timeCell="{ record }">
        <a-tooltip :content="activeTab === 'samples' ? record.sampledAt : record.hourBucket">
          <span class="mono">{{ formatMinute(activeTab === 'samples' ? record.sampledAt : record.hourBucket) }}</span>
        </a-tooltip>
      </template>

      <template #docCount="{ record }">
        <span class="mono">{{ formatDocCount(record.docCount) }}</span>
      </template>
      <template #sizeBytes="{ record }">
        <span class="mono">{{ formatSizeBytes(record.sizeBytes) }}</span>
      </template>
      <template #slotCount="{ record }">
        <span class="mono">{{ dashIfNull(record.slotCount) }}</span>
      </template>
      <template #sampleCount="{ record }">
        <span class="mono">{{ dashIfNull(record.sampleCount) }}</span>
      </template>
      <template #docCountLastSum="{ record }">
        <span class="mono">{{ dashIfNull(record.docCountLastSum) }}</span>
      </template>
      <template #docCountMax="{ record }">
        <span class="mono">{{ dashIfNull(record.docCountMax) }}</span>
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
  </main>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from "vue";
import { useI18n } from "vue-i18n";
import type { TableColumnData } from "@arco-design/web-vue";
import { api, notifyApiError } from "../api/client";
import { toSlotStatsHourlyPage, toSlotStatsSamplePage } from "../api/mappers";
import { useAuthStore } from "../stores/auth";
import { debounce } from "../lib/debounce";
import type { PageView, SlotStatsHourlyRow, SlotStatsSampleRow } from "../lib/types";

type StatsTab = "samples" | "hourly";
type StatsRow = SlotStatsSampleRow | SlotStatsHourlyRow;

const SAMPLES_SORT = "sampledAt,desc";
const HOURLY_SORT = "hourBucket,desc";
const FILTER_DEBOUNCE_MS = 300;

const { t } = useI18n();
const authStore = useAuthStore();

const activeTab = ref<StatsTab>("samples");
const pageData = ref<PageView<StatsRow>>({
  content: [],
  page: { number: 1, size: 20, totalElements: 0, totalPages: 0 },
});
const loading = ref(false);

const slotIdInput = ref("");
const slotIdFilter = ref("");
const categoryInput = ref("");
const categoryFilter = ref("");
const ownerInput = ref("");
const ownerFilter = ref("");
const timeRange = ref<[Date, Date] | undefined>(undefined);
const page = ref(1);
const pageSize = ref(20);

const debouncedSlotId = debounce((value: string) => {
  slotIdFilter.value = value;
}, FILTER_DEBOUNCE_MS);
const debouncedCategory = debounce((value: string) => {
  categoryFilter.value = value;
}, FILTER_DEBOUNCE_MS);
const debouncedOwner = debounce((value: string) => {
  ownerFilter.value = value;
}, FILTER_DEBOUNCE_MS);
watch(slotIdInput, (value) => debouncedSlotId(value));
watch(categoryInput, (value) => debouncedCategory(value));
watch(ownerInput, (value) => debouncedOwner(value));

watch([slotIdFilter, categoryFilter, ownerFilter, timeRange], () => {
  page.value = 1;
});
onUnmounted(() => {
  debouncedSlotId.cancel();
  debouncedCategory.cancel();
  debouncedOwner.cancel();
});

function onTabChange(key: string | number): void {
  activeTab.value = key === "hourly" ? "hourly" : "samples";
  pageData.value = { content: [], page: { number: 1, size: pageSize.value, totalElements: 0, totalPages: 0 } };
  page.value = 1;
}

function onPageChange(next: number): void {
  page.value = next;
}

function onPageSizeChange(next: number): void {
  pageSize.value = next;
  page.value = 1;
}

function categoryValues(): string[] | undefined {
  if (categoryFilter.value === "") return undefined;
  const values = categoryFilter.value
    .split(",")
    .map((s) => s.trim())
    .filter((s) => s !== "");
  return values.length > 0 ? values : undefined;
}

function reset(): void {
  slotIdInput.value = "";
  slotIdFilter.value = "";
  categoryInput.value = "";
  categoryFilter.value = "";
  ownerInput.value = "";
  ownerFilter.value = "";
  timeRange.value = undefined;
  page.value = 1;
  pageSize.value = 20;
}

let fetchSeq = 0;
async function loadStats(): Promise<void> {
  const seq = ++fetchSeq;
  loading.value = true;
  try {
    if (activeTab.value === "samples") {
      const model = await api.slotStats.listSamples({
        slotId: slotIdFilter.value !== "" ? slotIdFilter.value : undefined,
        category: categoryValues(),
        owner: authStore.isRoot && ownerFilter.value !== "" ? ownerFilter.value : undefined,
        from: timeRange.value?.[0],
        to: timeRange.value?.[1],
        page: page.value - 1,
        size: pageSize.value,
        sort: SAMPLES_SORT,
      });
      if (seq === fetchSeq) {
        pageData.value = toSlotStatsSamplePage(model);
      }
    } else {
      const model = await api.slotStats.listHourly({
        category: categoryValues(),
        owner: authStore.isRoot && ownerFilter.value !== "" ? ownerFilter.value : undefined,
        from: timeRange.value?.[0],
        to: timeRange.value?.[1],
        page: page.value - 1,
        size: pageSize.value,
        sort: HOURLY_SORT,
      });
      if (seq === fetchSeq) {
        pageData.value = toSlotStatsHourlyPage(model);
      }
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

watch([activeTab, slotIdFilter, categoryFilter, ownerFilter, timeRange, page, pageSize], () => {
  void loadStats();
});
onMounted(() => {
  void loadStats();
});

function rowKeyOf(record: StatsRow): string {
  if ("sampledAt" in record) {
    return `${record.slotId}#${record.sampledAt}`;
  }
  return `${record.hourBucket}#${record.owner}#${record.category}#${record.agentId}`;
}
const tableData = computed<Array<StatsRow & { key: string }>>(() =>
  pageData.value.content.map((row) => ({ ...row, key: rowKeyOf(row) })),
);

function dashIfNull(value: number | null): string {
  return value === null ? "—" : String(value);
}
function formatDocCount(value: number | null): string {
  if (value === null) {
    return "—";
  }
  return value === -1 ? t("slotStats.unknown") : String(value);
}
function formatSizeBytes(value: string | null): string {
  if (value === null) {
    return "—";
  }
  return value === "unknown" ? t("slotStats.unknown") : value;
}

function formatMinute(iso: string): string {
  return iso.slice(0, 16).replace("T", " ");
}

const hasAnyFilter = computed(
  () =>
    slotIdFilter.value !== "" ||
    categoryFilter.value !== "" ||
    ownerFilter.value !== "" ||
    timeRange.value !== undefined,
);
const emptyText = computed(() =>
  hasAnyFilter.value ? t("slotStats.emptyFiltered") : t("slotStats.empty"),
);

const columns = computed<TableColumnData[]>(() => {
  if (activeTab.value === "samples") {
    return [
      { title: t("slotStats.columns.slotId"), dataIndex: "slotId", slotName: "slotIdCell", width: 170 },
      { title: t("slotStats.columns.category"), dataIndex: "category", width: 110 },
      { title: t("slotStats.columns.owner"), dataIndex: "owner", slotName: "ownerCell", width: 100 },
      { title: t("slotStats.columns.agentId"), dataIndex: "agentId", slotName: "agentIdCell", width: 150 },
      { title: t("slotStats.columns.sampledAt"), dataIndex: "sampledAt", slotName: "timeCell", width: 140 },
      { title: t("slotStats.columns.docCount"), slotName: "docCount", width: 100 },
      { title: t("slotStats.columns.sizeBytes"), slotName: "sizeBytes", width: 120 },
    ];
  }
  return [
    { title: t("slotStats.columns.hourBucket"), dataIndex: "hourBucket", slotName: "timeCell", width: 140 },
    { title: t("slotStats.columns.category"), dataIndex: "category", width: 110 },
    { title: t("slotStats.columns.owner"), dataIndex: "owner", slotName: "ownerCell", width: 100 },
    { title: t("slotStats.columns.agentId"), dataIndex: "agentId", slotName: "agentIdCell", width: 150 },
    { title: t("slotStats.columns.slotCount"), slotName: "slotCount", width: 90 },
    { title: t("slotStats.columns.sampleCount"), slotName: "sampleCount", width: 90 },
    { title: t("slotStats.columns.docCountLastSum"), slotName: "docCountLastSum", width: 150 },
    { title: t("slotStats.columns.docCountMax"), slotName: "docCountMax", width: 140 },
  ];
});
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
.filters {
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
.pager {
  display: flex;
  justify-content: flex-end;
  padding-top: 10px;
}
:deep(.arco-table-th) {
  white-space: nowrap;
}
</style>
