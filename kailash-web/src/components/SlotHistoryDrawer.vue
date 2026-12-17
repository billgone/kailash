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
      <span v-if="slotView.callerApp" class="drawer-caller">{{ slotView.callerApp }} / {{ slotView.callerRun }}</span>
    </template>

    <a-spin :loading="loading" style="width: 100%">
      <a-table
        :columns="columns"
        :data="events"
        size="small"
        :pagination="false"
        :bordered="false"
        row-key="id"
      >
        <template #empty>
          <a-empty :description="$t('audit.history.empty')" />
        </template>
        <template #occurredAt="{ record }">
          <a-tooltip :content="isoOrDash(record.occurredAt)">
            <span class="mono">{{ relativeTime(record.occurredAt) }}</span>
          </a-tooltip>
        </template>
        <template #eventType="{ record }">
          <a-tag :color="eventTypeColor(record.eventType)" size="small">{{ record.eventType }}</a-tag>
        </template>
        <template #outcome="{ record }">
          <a-tag
            :color="record.outcome === 'SUCCESS' ? 'green' : 'red'"
            size="small"
          >
            {{ record.outcome }}
          </a-tag>
        </template>
        <template #triggerSource="{ record }">
          <span>{{ record.triggerSource || "-" }}</span>
        </template>
        <template #duration="{ record }">
          <span class="mono">{{ formatDuration(record.durationMs) }}</span>
        </template>
      </a-table>
    </a-spin>
  </a-drawer>
</template>

<script setup lang="ts">
import { ref, watch } from "vue";
import { useI18n } from "vue-i18n";
import type { TableColumnData } from "@arco-design/web-vue";
import { api, notifyApiError } from "../api/client";
import type { AuditEventView } from "kailash-client-ts";
import type { SlotView } from "../lib/types";

const props = defineProps<{ visible: boolean; slotView: SlotView | null }>();
const emit = defineEmits<{ "update:visible": [visible: boolean] }>();

const { t } = useI18n();

const loading = ref(false);
const events = ref<AuditEventView[]>([]);

const columns = [
  { title: t('audit.columns.occurredAt'), dataIndex: 'occurredAt', slotName: 'occurredAt', width: 180 },
  { title: t('audit.columns.eventType'), dataIndex: 'eventType', slotName: 'eventType', width: 160 },
  { title: t('audit.columns.outcome'), dataIndex: 'outcome', slotName: 'outcome', width: 100 },
  { title: t('audit.columns.triggerSource'), dataIndex: 'triggerSource', slotName: 'triggerSource', width: 120 },
  { title: t('audit.columns.duration'), dataIndex: 'durationMs', slotName: 'duration', width: 100 },
] as TableColumnData[];

async function loadHistory(): Promise<void> {
  if (props.slotView === null) return;
  loading.value = true;
  try {
    events.value = await api.audit.auditSlotHistory({ slotId: props.slotView.slotId });
  } catch (e) {
    await notifyApiError(e);
  } finally {
    loading.value = false;
  }
}

watch(
  () => [props.visible, props.slotView?.slotId] as const,
  ([visible]) => {
    if (visible) {
      events.value = [];
      void loadHistory();
    }
  },
);

function onVisibleChange(visible: boolean): void {
  emit("update:visible", visible);
}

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
  if (eventType.startsWith("AUDIT")) return "red";
  return "gray";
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
:deep(.arco-table-th) {
  white-space: nowrap;
}
</style>
