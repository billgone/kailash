<!--

    Copyright (c) 2026 Yiting Qiang
    SPDX-License-Identifier: BUSL-1.1

-->
<template>
  <a-drawer
    :visible="visible"
    :width="560"
    placement="right"
    :footer="false"
    :mask="true"
    :closable="false"
    @update:visible="onVisibleChange"
  >
    <template v-if="slotView" #title>
      <span class="mono">{{ slotView.slotId }}</span>
      <span class="drawer-sub">{{ slotView.category }} · {{ slotView.resourceName }}</span>
    </template>
    <a-tabs v-model:active-key="activeTab">
      <a-tab-pane key="health" :title="$t('probe.tabs.health')">
        <a-spin :loading="healthLoading" style="width: 100%">
          <a-descriptions v-if="health" :column="1" size="small" bordered>
            <a-descriptions-item :label="$t('probe.health.status')">
              <a-tag :color="statusBg(health.status ?? '')" :style="{ color: statusFg(health.status ?? '') }" size="small">
                {{ health.status }}
              </a-tag>
            </a-descriptions-item>
            <a-descriptions-item :label="$t('probe.health.detail')">
              <span class="mono">{{ health.healthDetail || "—" }}</span>
            </a-descriptions-item>
            <a-descriptions-item :label="$t('probe.health.probedAt')">
              <span class="mono">{{ isoOrDash(health.probedAt) }}</span>
            </a-descriptions-item>
          </a-descriptions>
        </a-spin>
      </a-tab-pane>
      <a-tab-pane key="logs" :title="$t('probe.tabs.logs')">
        <a-input-search
          v-model="logQueryInput"
          size="small"
          :placeholder="$t('probe.logs.searchPlaceholder')"
          style="margin-bottom: 8px"
          allow-clear
        />
        <pre class="log-lines">{{ logLines }}</pre>
        <a-pagination
          :total="logsTotal"
          :current="logsPage"
          :page-size="LOGS_PAGE_SIZE"
          size="mini"
          simple
          style="margin-top: 8px"
          @change="onLogsPageChange"
        />
      </a-tab-pane>
      <a-tab-pane key="stats" :title="$t('probe.tabs.stats')">
        <a-spin :loading="statsLoading" style="width: 100%">
          <a-descriptions v-if="stats" :column="1" size="small" bordered>
            <a-descriptions-item v-if="stats.docCount !== undefined" :label="$t('probe.stats.documents')">
              <span class="mono">{{ stats.docCount }}</span>
            </a-descriptions-item>
            <a-descriptions-item v-if="stats.sizeBytes !== undefined" :label="$t('probe.stats.storage')">
              <span class="mono">{{ stats.sizeBytes }}</span>
            </a-descriptions-item>
            <a-descriptions-item
              v-for="[key, value] in statsEntries"
              :key="key"
              :label="key"
            >
              <span class="mono">{{ value }}</span>
            </a-descriptions-item>
          </a-descriptions>
        </a-spin>
      </a-tab-pane>
    </a-tabs>
  </a-drawer>
</template>

<script setup lang="ts">
import { computed, ref, watch } from "vue";
import type { SlotView } from "../lib/types";
import type { HealthProbe, StatsProbe } from "kailash-client-ts";
import { api, notifyApiError } from "../api/client";
import { statusBg, statusFg } from "../lib/statusColor";
import { debounce } from "../lib/debounce";

const props = defineProps<{ visible: boolean; slotView: SlotView | null }>();
const emit = defineEmits<{ "update:visible": [visible: boolean] }>();

const LOGS_PAGE_SIZE = 20;

const activeTab = ref<"health" | "logs" | "stats">("health");
const health = ref<HealthProbe | null>(null);
const healthLoading = ref(false);
const stats = ref<StatsProbe | null>(null);
const statsLoading = ref(false);

const logQueryInput = ref("");
const logQuery = ref("");
const logsPage = ref(1);
const logsTotal = ref(0);
const logEntries = ref<Array<Record<string, unknown>>>([]);
const logsLoading = ref(false);
const debouncedLogSearch = debounce((value: string) => {
  logQuery.value = value;
  logsPage.value = 1;
  void loadLogs();
}, 300);
watch(logQueryInput, (value) => debouncedLogSearch(value));

const logLines = computed(() =>
  logsLoading.value
    ? "..."
    : logEntries.value.map((e) => JSON.stringify(e)).join("\n") || "—",
);

const statsEntries = computed(() =>
  stats.value?.extra ? Object.entries(stats.value.extra) : [],
);

function isoOrDash(d: Date | undefined): string {
  return d === undefined ? "—" : d.toISOString();
}

async function loadHealth(): Promise<void> {
  if (props.slotView === null) return;
  healthLoading.value = true;
  try {
    health.value = await api.probes.health({ slotId: props.slotView.slotId });
  } catch (e) {
    await notifyApiError(e);
  } finally {
    healthLoading.value = false;
  }
}

let logsFetchSeq = 0;
async function loadLogs(): Promise<void> {
  if (props.slotView === null) return;
  const seq = ++logsFetchSeq;
  logsLoading.value = true;
  try {
    const result = await api.probes.logs({
      slotId: props.slotView.slotId,
      page: logsPage.value - 1,
      size: LOGS_PAGE_SIZE,
      query: logQuery.value !== "" ? logQuery.value : undefined,
    });
    if (seq === logsFetchSeq) {
      logEntries.value = result.entries ?? [];
      logsTotal.value = result.total ?? 0;
    }
  } catch (e) {
    if (seq === logsFetchSeq) {
      await notifyApiError(e);
    }
  } finally {
    if (seq === logsFetchSeq) {
      logsLoading.value = false;
    }
  }
}

async function loadStats(): Promise<void> {
  if (props.slotView === null) return;
  statsLoading.value = true;
  try {
    stats.value = await api.probes.stats({ slotId: props.slotView.slotId });
  } catch (e) {
    await notifyApiError(e);
  } finally {
    statsLoading.value = false;
  }
}

watch(activeTab, (tab) => {
  if (!props.visible || props.slotView === null) return;
  if (tab === "logs" && logEntries.value.length === 0 && logsTotal.value === 0) {
    void loadLogs();
  } else if (tab === "stats" && stats.value === null) {
    void loadStats();
  }
});

watch(
  () => [props.visible, props.slotView?.slotId] as const,
  ([visible]) => {
    if (visible) {
      activeTab.value = "health";
      health.value = null;
      stats.value = null;
      logQueryInput.value = "";
      logQuery.value = "";
      logsPage.value = 1;
      logsTotal.value = 0;
      logEntries.value = [];
      void loadHealth();
    }
  },
);

function onLogsPageChange(next: number): void {
  logsPage.value = next;
  void loadLogs();
}

function onVisibleChange(visible: boolean): void {
  emit("update:visible", visible);
}
</script>

<style scoped>
.mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12px;
}
.drawer-sub {
  margin-left: 10px;
  font-size: 12px;
  color: var(--color-text-3);
}
.log-lines {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12px;
  background: var(--color-fill-1);
  border: 1px solid var(--color-border-1);
  border-radius: 4px;
  padding: 8px 10px;
  margin: 0;
  white-space: pre-wrap;
  word-break: break-all;
}
</style>
