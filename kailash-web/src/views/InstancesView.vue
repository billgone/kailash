<!--

    Copyright (c) 2026 Yiting Qiang
    SPDX-License-Identifier: BUSL-1.1

-->
<template>
  <main class="content">
    <div class="toolbar">
      <h1>{{ $t("nav.instances") }}</h1>
      <span class="count">{{ $t("common.count", { n: rows.length }) }}</span>
      <div class="spacer" />

      <a-select
        v-model="selCategory"
        size="small"
        style="width: 200px"
        :placeholder="$t('instances.categoryPlaceholder')"
        :loading="categoriesLoading"
      >
        <a-option v-for="c in categories" :key="c.category" :value="c.category">{{ c.category }}</a-option>
      </a-select>
    </div>

    <a-table
      :columns="columns"
      :data="rows"
      size="small"
      :pagination="false"
      :bordered="false"
      :loading="loading"
      row-key="name"
      :expandable="{ width: 30 }"
    >
      <template #empty>
        <a-empty :description="emptyText" />
      </template>
      <template #name="{ record }">
        <span class="mono">{{ record.name }}</span>
      </template>
      <template #versionCell="{ record }">
        <span class="mono">{{ record.version || "—" }}</span>
      </template>
      <template #healthy="{ record }">

        <a-tag
          v-if="record.healthy === true"
          :color="statusBg('PROVISIONED')"
          :style="{ color: statusFg('PROVISIONED') }"
          size="small"
        >{{ $t("instances.healthy") }}</a-tag>
        <a-tag
          v-else-if="record.healthy === false"
          :color="statusBg('FAILED')"
          :style="{ color: statusFg('FAILED') }"
          size="small"
        >{{ $t("instances.unhealthy") }}</a-tag>
        <span v-else>—</span>
      </template>
      <template #lastProbedAt="{ record }">
        <a-tooltip v-if="record.lastProbedAt !== ''" :content="record.lastProbedAt">
          <span class="mono">{{ formatElapsed(record.lastProbedAt, nowMs) }}{{ $t("common.ago") }}</span>
        </a-tooltip>
        <span v-else>—</span>
      </template>
      <template #gauges="{ record }">

        <span v-if="record.gauges === null" class="mono">—</span>
        <span v-else-if="gaugeEntries(record).length === 0">{{ $t("instances.noGauges") }}</span>
        <span v-else class="mono gauges">
          <span v-for="[key, value] in gaugeEntries(record)" :key="key" class="gauge-item">
            {{ key }}: {{ value }}
          </span>
        </span>
      </template>
      <template #activeSlotsCell="{ record }">
        <span class="mono">{{ record.activeSlots ?? "—" }}</span>
      </template>
      <template #capacityCell="{ record }">
        <span class="mono">{{ record.capacity ?? "—" }}</span>
      </template>
      <template #expand-row="{ record }">
        <div class="expand-body">
          <span class="expand-label">{{ $t("instances.lastProbeDetail") }}</span>
          <span class="mono">{{ record.lastProbeDetail ?? "—" }}</span>
        </div>
      </template>
    </a-table>
  </main>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import { useI18n } from "vue-i18n";
import type { TableColumnData } from "@arco-design/web-vue";
import { api, notifyApiError } from "../api/client";
import { toViewCategory, toViewInstance } from "../api/mappers";
import { formatElapsed } from "../lib/ttl";
import { statusBg, statusFg } from "../lib/statusColor";
import { useUrlState } from "../lib/urlState";
import { readStringParam } from "../lib/listQuery";
import type { CategoryView, InstanceView } from "../lib/types";

const route = useRoute();
const router = useRouter();
const { t } = useI18n();
const { applyQuery } = useUrlState(route, router);

const categoriesLoading = ref(false);
const categoriesFailed = ref(false);
const categories = ref<CategoryView[]>([]);
const selCategory = ref(readStringParam(route.query.category) ?? "");
const loading = ref(false);
const rows = ref<InstanceView[]>([]);

async function loadCategories(): Promise<void> {
  categoriesLoading.value = true;
  try {
    categories.value = (await api.categories.listCategories()).map(toViewCategory);
    categoriesFailed.value = false;

    if (selCategory.value === "" && categories.value.length > 0) {
      selCategory.value = categories.value[0]!.category;
    }
  } catch (e) {

    categoriesFailed.value = true;
    await notifyApiError(e);
  } finally {
    categoriesLoading.value = false;
  }
}

let fetchSeq = 0;
async function loadInstances(): Promise<void> {
  if (selCategory.value === "") {
    rows.value = [];
    return;
  }
  const seq = ++fetchSeq;
  loading.value = true;
  try {
    const list = await api.instances.listInstances({ category: selCategory.value });
    if (seq === fetchSeq) {
      rows.value = list.map(toViewInstance);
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

watch(selCategory, () => {
  applyQuery({ category: selCategory.value !== "" ? selCategory.value : undefined });
  void loadInstances();
});

onMounted(() => {
  void loadCategories();
});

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

function gaugeEntries(record: InstanceView): [string, number][] {
  return Object.entries(record.gauges ?? {});
}

const emptyText = computed(() => (categoriesFailed.value ? t("instances.loadFailed") : t("instances.empty")));

const columns = computed<TableColumnData[]>(() => [
  { title: t("instances.columns.name"), dataIndex: "name", slotName: "name" },
  { title: t("instances.columns.version"), dataIndex: "version", slotName: "versionCell", width: 110 },
  { title: t("instances.columns.healthy"), dataIndex: "healthy", slotName: "healthy", width: 100 },
  { title: t("instances.columns.lastProbedAt"), dataIndex: "lastProbedAt", slotName: "lastProbedAt", width: 140 },
  { title: t("instances.columns.gauges"), dataIndex: "gauges", slotName: "gauges" },
  { title: t("instances.columns.activeSlots"), dataIndex: "activeSlots", slotName: "activeSlotsCell", width: 100 },
  { title: t("instances.columns.capacity"), dataIndex: "capacity", slotName: "capacityCell", width: 90 },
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
.mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12px;
}
.gauges {
  display: inline-flex;
  flex-wrap: wrap;
  gap: 2px 12px;
}
.gauge-item {
  white-space: nowrap;
}
.expand-body {
  display: flex;
  align-items: baseline;
  gap: 8px;
  padding: 4px 8px;
  font-size: 12px;
}
.expand-label {
  color: var(--color-text-2);
  white-space: nowrap;
}
:deep(.arco-table-th) {
  white-space: nowrap;
}
</style>
