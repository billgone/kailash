<!--

    Copyright (c) 2026 Yiting Qiang
    SPDX-License-Identifier: BUSL-1.1

-->
<template>
  <main class="content">
    <div class="toolbar">
      <h1>{{ $t("nav.audit") }}</h1>
      <div class="spacer" />
    </div>

    <a-tabs v-model:active-key="activeTab" type="rounded">
      <a-tab-pane key="events" :title="$t('audit.tabs.events')">
        <AuditEventsTab />
      </a-tab-pane>
      <a-tab-pane key="stats" :title="$t('audit.tabs.stats')">
        <AuditStatsTab />
      </a-tab-pane>
    </a-tabs>
  </main>
</template>

<script setup lang="ts">
import { ref } from "vue";
import AuditEventsTab from "../components/AuditEventsTab.vue";
import AuditStatsTab from "../components/AuditStatsTab.vue";

const activeTab = ref<"events" | "stats">("events");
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
.spacer {
  flex: 1;
}
</style>
