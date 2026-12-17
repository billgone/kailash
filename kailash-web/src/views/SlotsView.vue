<!--

    Copyright (c) 2026 Yiting Qiang
    SPDX-License-Identifier: BUSL-1.1

-->
<template>
  <main class="content">
    <div class="toolbar">
      <h1>{{ $t("nav.slots") }}</h1>
      <span class="count">{{ $t("common.count", { n: pageData.page.totalElements }) }}</span>
      <div class="spacer" />
      <a-input-search
        v-model="qInput"
        size="small"
        :placeholder="$t('slots.searchPlaceholder')"
        style="width: 240px"
        allow-clear
      />
      <a-button size="small" @click="reset">⟲ {{ $t("common.reset") }}</a-button>
      <a-button type="primary" size="small" @click="acquireVisible = true">
        {{ $t("slots.acquire") }}
      </a-button>
    </div>

    <div class="filter-tags">
      <FilterTagGroup
        v-model="selCategories"
        :label="$t('slots.filters.category')"
        :options="categoryOptions"
      />
      <a-divider direction="vertical" />
      <FilterTagGroup
        v-model="selStatuses"
        :label="$t('slots.filters.status')"
        :options="statusOptions"
      />
      <template v-if="authStore.isRoot">
        <a-divider direction="vertical" />
        <FilterTagGroup
          v-model="selOwners"
          :label="$t('slots.filters.owner')"
          :options="ownerOptions"
        />
      </template>
      <a-divider direction="vertical" />
      <FilterTagGroup
        v-model="selCallerApps"
        :label="$t('slots.filters.callerApp')"
        :options="callerAppOptions"
      />
      <FilterTagGroup
        v-model="selCallerRuns"
        :label="$t('slots.filters.callerRun')"
        :options="callerRunOptions"
      />
    </div>

    <a-table
      :columns="columns"
      :data="pageData.content"
      size="small"
      :pagination="false"
      :bordered="false"
      :loading="loading"
      row-key="slotId"
      @sorter-change="onSorterChange"
    >
      <template #empty>
        <a-empty :description="emptyText" />
      </template>
      <template #slotId="{ record }">
        <a-typography-paragraph copyable class="mono copyable">{{ record.slotId }}</a-typography-paragraph>
      </template>
      <template #categoryCell="{ record }">
        <router-link
          v-if="authStore.isRoot"
          class="cell-link"
          :to="{ path: '/categories', query: { select: record.category } }"
        >{{ record.category }}</router-link>
        <span v-else>{{ record.category }}</span>
      </template>
      <template #ownerCell="{ record }">

        <a-tooltip :disabled="!record.ownerUsername" :content="record.ownerUsername">
          <router-link
            v-if="authStore.isRoot && record.ownerUsername"
            class="cell-link"
            :to="{ path: '/users', query: { select: record.ownerUsername } }"
          >{{ record.ownerNickName || "-" }}</router-link>
          <span v-else>{{ record.ownerNickName || "-" }}</span>
        </a-tooltip>
      </template>
      <template #resourceName="{ record }">
        <a-typography-paragraph copyable class="mono copyable">{{ record.resourceName }}</a-typography-paragraph>
      </template>
      <template #connection="{ record }">

        <a-tooltip :content="secretFreeUrl(record)"><span class="mono ellipsis">{{ secretFreeUrl(record) }}</span></a-tooltip>
      </template>
      <template #status="{ record }">
        <a-tag :color="statusBg(record.status)" :style="{ color: statusFg(record.status) }" size="small">
          {{ record.status }}
        </a-tag>
      </template>
      <template #ttl="{ record }">
        <a-tooltip :content="$t('slots.ttlDeadline', { time: record.expiresAt })">
          <span class="mono" :class="{ 'ttl-low': ttlOf(record).low }">{{ ttlOf(record).text }}</span>
        </a-tooltip>
      </template>
      <template #actions="{ record }">
        <a-space :size="10" class="actions">
          <a-tooltip :content="$t('slots.actions.probe')">
            <a-link @click="openProbe(record)"><icon-eye /></a-link>
          </a-tooltip>
          <a-tooltip v-if="record.status === 'ALLOCATED'" :content="$t('slots.actions.provision')">
            <a-link :disabled="isBusy(record)" @click="provisionSlot(record)"><icon-play-circle /></a-link>
          </a-tooltip>
          <a-tooltip v-else-if="record.status !== 'FAILED'" :content="$t('slots.actions.snapshot')">
            <a-link :disabled="isBusy(record)" @click="snapshotSlot(record)"><icon-camera /></a-link>
          </a-tooltip>
          <a-tooltip :content="$t('slots.actions.credentials')">
            <a-link @click="openCredentials(record)"><icon-lock /></a-link>
          </a-tooltip>
          <a-tooltip :content="$t('slots.actions.history')">
            <a-link @click="openHistory(record)"><icon-history /></a-link>
          </a-tooltip>
          <ConnectivityTest :slotView="record" />
          <a-tooltip :content="$t('slots.actions.doReturn')">
            <a-popconfirm
              :content="$t('slots.actions.returnConfirm')"
              type="warning"
              :ok-text="$t('common.confirm')"
              :cancel-text="$t('common.cancel')"
              @ok="release(record)"
            >
              <a-link status="danger" :disabled="isBusy(record)"><icon-delete /></a-link>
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

    <AcquireSlotDialog v-model:visible="acquireVisible" :categories="enabledCategories" @create="onAcquire" />
    <CredentialsDialog v-model:visible="credentialsVisible" :slotView="credentialsSlot" />
    <ProbeDrawer v-model:visible="probeVisible" :slotView="probeSlot" />
    <SlotHistoryDrawer v-model:visible="historyVisible" :slotView="historySlot" />
  </main>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import { useI18n } from "vue-i18n";
import { Message } from "@arco-design/web-vue";
import { IconEye, IconCamera, IconPlayCircle, IconDelete, IconLock, IconHistory } from "@arco-design/web-vue/es/icon";
import type { TableColumnData } from "@arco-design/web-vue";
import FilterTagGroup, { type FilterOption } from "../components/FilterTagGroup.vue";
import AcquireSlotDialog from "../components/AcquireSlotDialog.vue";
import CredentialsDialog from "../components/CredentialsDialog.vue";
import ProbeDrawer from "../components/ProbeDrawer.vue";
import SlotHistoryDrawer from "../components/SlotHistoryDrawer.vue";
import ConnectivityTest from "../components/ConnectivityTest.vue";
import { useAuthStore } from "../stores/auth";
import { api, notifyApiError } from "../api/client";
import { toSlotsPage, toViewCategory } from "../api/mappers";
import type { AcquireRequest } from "kailash-client-ts";
import { formatTtl, type TtlResult } from "../lib/ttl";
import { secretFreeUrl } from "../lib/connection";
import { statusBg, statusFg } from "../lib/statusColor";
import { useUrlState } from "../lib/urlState";
import { splitListParam, readStringParam, readNumberParam } from "../lib/listQuery";
import { debounce } from "../lib/debounce";
import type { CategoryView, PageView, SlotView } from "../lib/types";
import { SLOT_STATUSES } from "../lib/types";

const route = useRoute();
const router = useRouter();
const { t } = useI18n();
const authStore = useAuthStore();
const { applyQuery } = useUrlState(route, router);

const pageData = ref<PageView<SlotView>>({
  content: [],
  page: { number: 1, size: 20, totalElements: 0, totalPages: 0 },
});
const loading = ref(false);

const qInput = ref(readStringParam(route.query.q) ?? "");
const q = ref(qInput.value);
const selCategories = ref<string[]>(splitListParam(route.query.category));
const selStatuses = ref<string[]>(splitListParam(route.query.status));
const selOwners = ref<string[]>(splitListParam(route.query.ownerUsername));
const selCallerApps = ref<string[]>(splitListParam(route.query.callerApp));
const selCallerRuns = ref<string[]>(splitListParam(route.query.callerRun));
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
    category: selCategories.value.length > 0 ? selCategories.value.join(",") : undefined,
    status: selStatuses.value.length > 0 ? selStatuses.value.join(",") : undefined,
    ownerUsername: selOwners.value.length > 0 ? selOwners.value.join(",") : undefined,
    callerApp: selCallerApps.value.length > 0 ? selCallerApps.value.join(",") : undefined,
    callerRun: selCallerRuns.value.length > 0 ? selCallerRuns.value.join(",") : undefined,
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
watch([selCategories, selStatuses, selOwners, selCallerApps, selCallerRuns], () => syncUrl(true));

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
  selCategories.value = [];
  selStatuses.value = [];
  selOwners.value = [];
  selCallerApps.value = [];
  selCallerRuns.value = [];
  sortField.value = "createdAt";
  sortAsc.value = false;
  page.value = 1;
  pageSize.value = 20;
  applyQuery({
    q: undefined,
    category: undefined,
    status: undefined,
    ownerUsername: undefined,
    callerApp: undefined,
    callerRun: undefined,
    page: "1",
    size: "20",
    sort: "createdAt,desc",
  });
}

onUnmounted(() => debouncedSearch.cancel());

const nowMs = ref(Date.now());
let ttlTimer: ReturnType<typeof setInterval> | undefined;
onMounted(() => {
  ttlTimer = setInterval(() => {
    nowMs.value = Date.now();
  }, 30_000);
});
onUnmounted(() => {
  if (ttlTimer !== undefined) {
    clearInterval(ttlTimer);
  }
});
function ttlOf(record: SlotView): TtlResult {
  return formatTtl(record.expiresAt, nowMs.value);
}

const categories = ref<CategoryView[]>([]);
const categoryOptions = computed<FilterOption[]>(() =>
  categories.value
    .filter((c) => c.category !== "demo")
    .map((c) => ({ value: c.category })),
);
const statusOptions: FilterOption[] = SLOT_STATUSES.map((s) => ({
  value: s,
  color: statusBg(s),
  textColor: statusFg(s),
}));

const ownerOptions = ref<FilterOption[]>([]);

const callerAppOptions = computed<FilterOption[]>(() => {
  const seen = new Set<string>();
  const result: FilterOption[] = [];
  for (const s of pageData.value.content) {
    if (s.callerApp && !seen.has(s.callerApp)) {
      seen.add(s.callerApp);
      result.push({ value: s.callerApp });
    }
  }
  return result;
});
const callerRunOptions = computed<FilterOption[]>(() => {
  const seen = new Set<string>();
  const result: FilterOption[] = [];
  for (const s of pageData.value.content) {
    if (s.callerRun && !seen.has(s.callerRun)) {
      seen.add(s.callerRun);
      result.push({ value: s.callerRun });
    }
  }
  return result;
});

async function loadCategories(): Promise<void> {
  try {
    categories.value = (await api.categories.listCategories()).map(toViewCategory);
  } catch (e) {
    await notifyApiError(e);
  }
}

async function loadOwnerOptions(): Promise<void> {
  try {
    ownerOptions.value = (await api.users.listUsers()).map((u) => ({
      value: u.username ?? "",
      display: u.nickName ?? "",
    }));
  } catch (e) {
    await notifyApiError(e);
  }
}

let fetchSeq = 0;
async function loadSlots(): Promise<void> {
  const seq = ++fetchSeq;
  loading.value = true;
  try {
    const model = await api.slotList.listSlots({
      category: selCategories.value.length > 0 ? selCategories.value.join(",") : undefined,
      status: selStatuses.value.length > 0 ? selStatuses.value.join(",") : undefined,
      ownerUsername: selOwners.value.length > 0 ? selOwners.value.join(",") : undefined,
      callerApp: selCallerApps.value.length > 0 ? selCallerApps.value.join(",") : undefined,
      callerRun: selCallerRuns.value.length > 0 ? selCallerRuns.value.join(",") : undefined,
      q: q.value !== "" ? q.value : undefined,
      page: page.value - 1,
      size: pageSize.value,
      sort: `${sortField.value},${sortAsc.value ? "asc" : "desc"}`,
    });
    if (seq === fetchSeq) {
      pageData.value = toSlotsPage(model);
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
  [q, selCategories, selStatuses, selOwners, selCallerApps, selCallerRuns, page, pageSize, sortField, sortAsc],
  () => {
    void loadSlots();
  },
);
onMounted(() => {
  void loadSlots();
  void loadCategories();
  if (authStore.isRoot) {
    void loadOwnerOptions();
  }
});

const columns = computed<TableColumnData[]>(() => {
  const sortOrder = (field: string): "ascend" | "descend" | undefined =>
    sortField.value === field ? (sortAsc.value ? "ascend" : "descend") : undefined;
  return [
    { title: t("slots.columns.slotId"), dataIndex: "slotId", slotName: "slotId", width: 170, sortable: { sortDirections: ["ascend", "descend"] }, sortOrder: sortOrder("slotId") },
    { title: t("slots.columns.category"), dataIndex: "category", slotName: "categoryCell", width: 132, sortable: { sortDirections: ["ascend", "descend"] }, sortOrder: sortOrder("category") },
    { title: t("slots.columns.resource"), dataIndex: "resourceName", slotName: "resourceName", width: 220, sortable: { sortDirections: ["ascend", "descend"] }, sortOrder: sortOrder("resourceName") },

    { title: t("slots.columns.connection"), dataIndex: "connection", slotName: "connection", width: 420, ellipsis: true },
    { title: t("slots.columns.status"), dataIndex: "status", slotName: "status", width: 116, sortable: { sortDirections: ["ascend", "descend"] }, sortOrder: sortOrder("status") },
    { title: t("slots.columns.owner"), dataIndex: "ownerUsername", slotName: "ownerCell", width: 140, sortable: { sortDirections: ["ascend", "descend"] }, sortOrder: sortOrder("ownerUsername") },
    { title: t("slots.columns.callerApp"), dataIndex: "callerApp", width: 132, sortable: { sortDirections: ["ascend", "descend"] }, sortOrder: sortOrder("callerApp") },
    { title: t("slots.columns.ttl"), dataIndex: "expiresAt", slotName: "ttl", width: 130, sortable: { sortDirections: ["ascend", "descend"] }, sortOrder: sortOrder("expiresAt") },
    { title: t("slots.columns.actions"), slotName: "actions", width: 150 },
  ];
});

const hasAnyFilter = computed(
  () =>
    q.value !== "" ||
    selCategories.value.length > 0 ||
    selStatuses.value.length > 0 ||
    selOwners.value.length > 0 ||
    selCallerApps.value.length > 0 ||
    selCallerRuns.value.length > 0,
);
const emptyText = computed(() => (hasAnyFilter.value ? t("slots.emptyFiltered") : t("slots.empty")));

const enabledCategories = computed(() => categories.value.filter((c) => c.enabled && c.category !== "demo"));
const acquireVisible = ref(false);
const credentialsVisible = ref(false);
const credentialsSlot = ref<SlotView | null>(null);
const probeVisible = ref(false);
const probeSlot = ref<SlotView | null>(null);
const historyVisible = ref(false);
const historySlot = ref<SlotView | null>(null);

function openCredentials(slot: SlotView): void {
  credentialsSlot.value = slot;
  credentialsVisible.value = true;
}
function openProbe(slot: SlotView): void {
  probeSlot.value = slot;
  probeVisible.value = true;
}
function openHistory(slot: SlotView): void {
  historySlot.value = slot;
  historyVisible.value = true;
}

async function onAcquire(payload: Record<string, unknown>): Promise<void> {
  try {
    await api.slots.acquire({
      acquireRequest: { spec: payload as unknown as AcquireRequest["spec"] },
    });
    await loadSlots();
  } catch (e) {
    await notifyApiError(e);
  }
}

const busySlotId = ref<string | null>(null);

function isBusy(record: SlotView): boolean {
  return busySlotId.value === record.slotId;
}

async function runRowAction(slot: SlotView, action: () => Promise<unknown>): Promise<void> {
  if (busySlotId.value !== null) {
    return;
  }
  busySlotId.value = slot.slotId;
  try {
    await action();
  } catch (e) {
    await notifyApiError(e);
  } finally {
    busySlotId.value = null;
  }
}

function provisionSlot(slot: SlotView): void {
  void runRowAction(slot, async () => {
    await api.slots.provision({ slotId: slot.slotId, provisionRequest: {} });
    await loadSlots();
  });
}

function snapshotSlot(slot: SlotView): void {
  void runRowAction(slot, async () => {
    const snap = await api.slots.snapshot({ slotId: slot.slotId });
    Message.success(t("slots.actions.snapshotDone", { id: snap.snapshotId ?? slot.slotId }));
  });
}

function release(slot: SlotView): void {
  void runRowAction(slot, async () => {
    await api.slots.release({ slotId: slot.slotId });
    await loadSlots();
  });
}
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
.filter-tags {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-bottom: 12px;
  flex-wrap: wrap;
}
.mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12px;
}
.copyable {
  margin-bottom: 0 !important;
  display: inline-flex;
}
.ellipsis {
  display: inline-block;
  max-width: 32ch;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  vertical-align: bottom;
}
.ttl-low {
  font-weight: 700;
  color: rgb(var(--danger-6));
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
