<!--

    Copyright (c) 2026 Yiting Qiang
    SPDX-License-Identifier: BUSL-1.1

-->
<template>
  <a-tooltip :content="$t('slots.actions.test')">
    <a-link :disabled="testing" @click="handleTest"><icon-wifi /></a-link>
  </a-tooltip>
</template>

<script setup lang="ts">
import { ref } from "vue";
import { useI18n } from "vue-i18n";
import { Notification } from "@arco-design/web-vue";
import { IconWifi } from "@arco-design/web-vue/es/icon";
import { api, apiErrorMessage } from "../api/client";
import type { SlotView } from "../lib/types";

const props = defineProps<{ slotView: SlotView }>();
const { t } = useI18n();
const testing = ref(false);

async function handleTest(): Promise<void> {
  if (testing.value) return;
  testing.value = true;
  try {
    const probe = await api.probes.health({ slotId: props.slotView.slotId });
    if (probe.status === "PROVISIONED") {
      const detail = probe.healthDetail ?? "";
      Notification.success({
        content: detail !== "" ? `${t("connectivity.success")} · ${detail}` : t("connectivity.success"),
      });
    } else {
      Notification.error({
        content: t("connectivity.failure", { message: probe.healthDetail || probe.status }),
      });
    }
  } catch (e) {
    Notification.error({ content: t("connectivity.failure", { message: await apiErrorMessage(e) }) });
  } finally {
    testing.value = false;
  }
}
</script>
