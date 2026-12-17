<!--

    Copyright (c) 2026 Yiting Qiang
    SPDX-License-Identifier: BUSL-1.1

-->
<template>
  <main class="content">
    <div class="toolbar">
      <h1>{{ $t("nav.snapshots") }}</h1>
      <span class="count">{{ $t("common.count", { n: pageData.page.totalElements }) }}</span>
      <div class="spacer" />
      <a-input-search
        v-model="qInput"
        size="small"
        :placeholder="$t('snapshots.searchPlaceholder')"
        style="width: 240px"
        allow-clear
      />
      <a-button size="small" @click="reset">⟲ {{ $t("common.reset") }}</a-button>
    </div>

    <a-table
      :columns="columns"
      :data="pageData.content"
      size="small"
      :pagination="false"
      :bordered="false"
      :loading="loading"
      row-key="snapshotId"
      @sorter-change="onSorterChange"
    >
      <template #empty>
        <a-empty :description="emptyText" />
      </template>
      <template #snapshotId="{ record }">
        <a-typography-paragraph copyable class="mono copyable">{{ record.snapshotId }}</a-typography-paragraph>
      </template>
      <template #slotIdCell="{ record }">
        <router-link class="cell-link" :to="{ path: '/slots', query: { q: record.slotId } }">
          {{ record.slotId }}
        </router-link>
      </template>
      <template #createdAt="{ record }">
        <a-tooltip :content="record.createdAt">
          <span class="mono">{{ formatElapsed(record.createdAt, nowMs) }}{{ $t("common.ago") }}</span>
        </a-tooltip>
      </template>

      <template #sizeBytes="{ record }">
        <span class="mono">{{ record.sizeBytes === null ? "—" : record.sizeBytes }}</span>
      </template>
      <template #actions="{ record }">
        <a-space :size="10" class="actions">
          <a-tooltip :content="$t('snapshots.actions.restore')">
            <a-popconfirm
              :content="$t('snapshots.actions.restoreConfirm')"
              type="warning"
              :ok-text="$t('common.confirm')"
              :cancel-text="$t('common.cancel')"
              @ok="restoreSnapshot(record)"
            >
              <a-link status="danger" :disabled="restoring"><icon-history /></a-link>
            </a-popconfirm>
          </a-tooltip>
        </a-space>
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
import { useRoute, useRouter } from "vue-router";
import { useI18n } from "vue-i18n";
import { IconHistory } from "@arco-design/web-vue/es/icon";
import type { TableColumnData } from "@arco-design/web-vue";
import { api, notifyApiError } from "../api/client";
import { toSnapshotsPage } from "../api/mappers";
import { formatElapsed } from "../lib/ttl";
import { useUrlState } from "../lib/urlState";
import { readStringParam, readNumberParam } from "../lib/listQuery";
import { debounce } from "../lib/debounce";
import type { PageView, SnapshotView } from "../lib/types";

const route = useRoute();
const router = useRouter();
const { t } = useI18n();
const { applyQuery } = useUrlState(route, router);

const pageData = ref<PageView<SnapshotView>>({
  content: [],
  page: { number: 1, size: 20, totalElements: 0, totalPages: 0 },
});
const loading = ref(false);

const qInput = ref(readStringParam(route.query.q) ?? "");
const q = ref(qInput.value);
const page = ref(readNumberParam(route.query.page, 1));
const pageSize = ref(readNumberParam(route.query.size, 20));
const [initSortField, initSortDir] = (readStringParam(route.query.sort) ?? "createdAt,desc").split(",");
const sortField = ref(initSortField);
const sortAsc = ref(initSortDir !== "desc");

function syncUrl(resetPage: boolean): void {
  if (resetPage) {
    page.value = 1;
  }
  applyQuery({
    q: q.value !== "" ? q.value : undefined,
    page: String(page.value),
    size: String(pageSize.value),
    sort: `${sortField.value},${sortAsc.value ? "asc" : "desc"}`,
  });
}

const debouncedSearch = debounce((value: string) => {
  q.value = value;
  syncUrl(true);
}, 300);
watch(qInput, (value) => debouncedSearch(value));
onUnmounted(() => debouncedSearch.cancel());

function onSorterChange(dataIndex: string, direction: string): void {
  if (direction === "") {
    sortField.value = "createdAt";
    sortAsc.value = false;
  } else {
    sortField.value = dataIndex;
    sortAsc.value = direction === "ascend";
  }
  syncUrl(true);
}

function onPageChange(next: number): void {
  page.value = next;
  syncUrl(false);
}

function onPageSizeChange(next: number): void {
  pageSize.value = next;
  syncUrl(true);
}

function reset(): void {
  qInput.value = "";
  q.value = "";
  sortField.value = "createdAt";
  sortAsc.value = false;
  page.value = 1;
  pageSize.value = 20;
  applyQuery({ q: undefined, page: "1", size: "20", sort: "createdAt,desc" });
}

const nowMs = ref(Date.now());
let tickTimer: ReturnType<typeof setInterval> | undefined;
onMounted(() => {
  tickTimer = setInterval(() => {
    nowMs.value = Date.now();
  }, 30_000);
});
onUnmounted(() => {
  if (tickTimer !== undefined) {
    clearInterval(tickTimer);
  }
});

let fetchSeq = 0;
async function loadSnapshots(): Promise<void> {
  const seq = ++fetchSeq;
  loading.value = true;
  try {
    const model = await api.slotList.listSnapshots({
      q: q.value !== "" ? q.value : undefined,
      page: page.value - 1,
      size: pageSize.value,
      sort: `${sortField.value},${sortAsc.value ? "asc" : "desc"}`,
    });
    if (seq === fetchSeq) {
      pageData.value = toSnapshotsPage(model);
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

watch([q, page, pageSize, sortField, sortAsc], () => {
  void loadSnapshots();
});
onMounted(() => {
  void loadSnapshots();
});

const restoring = ref(false);
function restoreSnapshot(snap: SnapshotView): void {
  if (restoring.value) return;
  restoring.value = true;
  void (async () => {
    try {
      await api.snapshots.restore({ snapshotId: snap.snapshotId });
      await loadSnapshots();
    } catch (e) {
      await notifyApiError(e);
    } finally {
      restoring.value = false;
    }
  })();
}

const columns = computed<TableColumnData[]>(() => {
  const sortOrder = (field: string): "ascend" | "descend" | undefined =>
    sortField.value === field ? (sortAsc.value ? "ascend" : "descend") : undefined;
  return [
    { title: t("snapshots.columns.snapshotId"), dataIndex: "snapshotId", slotName: "snapshotId", width: 170, sortable: { sortDirections: ["ascend", "descend"] }, sortOrder: sortOrder("snapshotId") },
    { title: t("snapshots.columns.slotId"), dataIndex: "slotId", slotName: "slotIdCell", width: 170, sortable: { sortDirections: ["ascend", "descend"] }, sortOrder: sortOrder("slotId") },
    { title: t("snapshots.columns.createdAt"), dataIndex: "createdAt", slotName: "createdAt", width: 200, sortable: { sortDirections: ["ascend", "descend"] }, sortOrder: sortOrder("createdAt") },
    { title: t("snapshots.columns.sizeBytes"), dataIndex: "sizeBytes", slotName: "sizeBytes", width: 120 },
    { title: t("snapshots.columns.actions"), slotName: "actions", width: 100 },
  ];
});

const emptyText = computed(() =>
  q.value !== "" ? t("snapshots.emptyFiltered") : t("snapshots.empty"),
);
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
.mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12px;
}
.copyable {
  margin-bottom: 0 !important;
  display: inline-flex;
}
.actions :deep(.arco-link) {
  color: var(--color-text-2);
}
.actions :deep(.arco-link:hover) {
  color: rgb(var(--primary-6));
}
.actions :deep(.arco-link.arco-link-danger) {
  color: var(--color-text-2);
}
.actions :deep(.arco-link.arco-link-danger:hover) {
  color: rgb(var(--danger-6));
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
