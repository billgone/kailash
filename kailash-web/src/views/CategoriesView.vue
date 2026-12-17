<!--

    Copyright (c) 2026 Yiting Qiang
    SPDX-License-Identifier: BUSL-1.1

-->
<template>
  <main class="content">
    <div class="toolbar">
      <h1>{{ $t("nav.categories") }}</h1>
      <span class="count">{{ $t("common.count", { n: rows.length }) }}</span>
      <div class="spacer" />
      <a-input-search
        v-model="qInput"
        size="small"
        :placeholder="$t('categories.searchPlaceholder')"
        style="width: 240px"
        allow-clear
      />
      <a-button size="small" @click="reset">⟲ {{ $t("common.reset") }}</a-button>
    </div>

    <div class="filter-tags">
      <FilterTagGroup v-model="selEnabled" :label="$t('categories.filters.status')" :options="enabledOptions" />
    </div>

    <a-table
      :columns="columns"
      :data="filteredRows"
      size="small"
      :pagination="false"
      :bordered="false"
      :loading="loading"
      row-key="category"
      :row-selection="{ type: 'radio', selectedRowKeys }"
      @sorter-change="onSorterChange"
      @selection-change="onSelectionChange"
    >
      <template #empty>
        <a-empty :description="emptyText" />
      </template>
      <template #enabled="{ record }">
        <a-tag
          v-if="record.enabled"
          :color="statusBg('PROVISIONED')"
          :style="{ color: statusFg('PROVISIONED') }"
          size="small"
        >{{ $t("categories.enabled") }}</a-tag>
        <a-tag v-else size="small">{{ $t("categories.disabled") }}</a-tag>
      </template>
      <template #catLink="{ record }">
        <router-link class="cell-link" :to="{ path: '/slots', query: { category: record.category } }">
          {{ record.category }}
        </router-link>
      </template>
      <template #versions="{ record }">
        <span class="mono">{{ record.supportedVersions.join(", ") || "—" }}</span>
      </template>
      <template #actions="{ record }">

        <a-popconfirm
          :content="$t('categories.disableConfirm')"
          type="warning"
          :ok-text="$t('common.confirm')"
          :cancel-text="$t('common.cancel')"
          :disabled="!record.enabled"
          @ok="onToggle(record, false)"
        >
          <a-switch
            :model-value="record.enabled"
            size="small"
            type="round"
            :loading="toggling === record.category"
            :disabled="toggling !== null"
            @change="onSwitchChange(record, $event as boolean)"
          />
        </a-popconfirm>
      </template>
    </a-table>
  </main>
</template>

<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from "vue";
import { useRoute } from "vue-router";
import { useI18n } from "vue-i18n";
import type { TableColumnData } from "@arco-design/web-vue";
import FilterTagGroup, { type FilterOption } from "../components/FilterTagGroup.vue";
import { api, notifyApiError } from "../api/client";
import { toViewCategory } from "../api/mappers";
import { statusBg, statusFg } from "../lib/statusColor";
import { sortByField } from "../lib/clientSort";
import { debounce } from "../lib/debounce";
import type { CategoryView } from "../lib/types";

const route = useRoute();
const { t } = useI18n();

const loading = ref(false);
const rows = ref<CategoryView[]>([]);

async function loadCategories(): Promise<void> {
  loading.value = true;
  try {
    rows.value = (await api.categories.listCategories()).map(toViewCategory);
  } catch (e) {
    await notifyApiError(e);
  } finally {
    loading.value = false;
  }
}

onMounted(() => {
  void loadCategories();
});

const toggling = ref<string | null>(null);

function onSwitchChange(record: CategoryView, next: boolean): void {
  if (next) {
    onToggle(record, true);
  }
}

function onToggle(record: CategoryView, next: boolean): void {
  if (toggling.value !== null) return;
  toggling.value = record.category;
  void (async () => {
    try {
      if (next) {
        await api.categories.enable({ category: record.category });
      } else {
        await api.categories.disable({ category: record.category });
      }
      record.enabled = next;
    } catch (e) {
      await notifyApiError(e);
    } finally {
      toggling.value = null;
    }
  })();
}

const qInput = ref("");
const q = ref("");
const selEnabled = ref<string[]>([]);
const sortField = ref<string | null>(null);
const sortAsc = ref(true);

const debouncedSearch = debounce((value: string) => {
  q.value = value;
}, 300);
watch(qInput, (value) => debouncedSearch(value));
onUnmounted(() => debouncedSearch.cancel());

const filteredRows = computed(() => {
  let result = rows.value;
  if (q.value !== "") {
    const needle = q.value.toLowerCase();
    result = result.filter((c) => c.category.toLowerCase().includes(needle));
  }
  if (selEnabled.value.length > 0) {

    result = result.filter((c) =>
      selEnabled.value.includes(c.enabled ? "enabled" : "disabled"),
    );
  }
  if (sortField.value !== null) {
    result = sortByField(result, sortField.value as keyof CategoryView & string, sortAsc.value);
  }
  return result;
});

const enabledOptions: FilterOption[] = [
  { value: "enabled", color: statusBg("PROVISIONED"), textColor: statusFg("PROVISIONED") },
  { value: "disabled" },
];

const columns = computed<TableColumnData[]>(() => {
  const sortOrder = (field: string): "ascend" | "descend" | undefined =>
    sortField.value === field ? (sortAsc.value ? "ascend" : "descend") : undefined;
  return [
    { title: t("categories.columns.category"), dataIndex: "category", slotName: "catLink", sortable: { sortDirections: ["ascend", "descend"] }, sortOrder: sortOrder("category") },
    { title: t("categories.columns.status"), slotName: "enabled", width: 110 },
    { title: t("categories.columns.versions"), slotName: "versions", sortable: { sortDirections: ["ascend", "descend"] }, sortOrder: sortOrder("supportedVersions") },
    { title: t("categories.columns.sdkVersion"), dataIndex: "sdkVersion", width: 120, sortable: { sortDirections: ["ascend", "descend"] }, sortOrder: sortOrder("sdkVersion") },
    { title: t("categories.columns.toggle"), slotName: "actions", width: 80 },
  ];
});

function onSorterChange(dataIndex: string, direction: string): void {
  if (direction === "") {
    sortField.value = null;
  } else {
    sortField.value = dataIndex;
    sortAsc.value = direction === "ascend";
  }
}

function reset(): void {
  qInput.value = "";
  q.value = "";
  selEnabled.value = [];
  sortField.value = null;
  sortAsc.value = true;
}

const selectedRowKeys = ref<string[]>([]);
function onSelectionChange(rowKeys: (string | number)[]): void {
  selectedRowKeys.value = rowKeys.map(String);
}

onMounted(async () => {
  const select = route.query.select;
  if (typeof select === "string" && select !== "") {
    selectedRowKeys.value = [select];
    await nextTick();

    for (const tr of Array.from(document.querySelectorAll(".arco-table-body tr"))) {
      const keyCell = Array.from(tr.querySelectorAll("td")).find(
        (td) => (td.textContent ?? "").trim() !== "",
      );
      if (keyCell?.textContent?.trim() === select) {
        tr.scrollIntoView({ block: "center" });
        break;
      }
    }
  }
});

const hasAnyFilter = computed(() => q.value !== "" || selEnabled.value.length > 0);
const emptyText = computed(() =>
  hasAnyFilter.value ? t("categories.emptyFiltered") : t("categories.empty"),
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
