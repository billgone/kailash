<!--

    Copyright (c) 2026 Yiting Qiang
    SPDX-License-Identifier: BUSL-1.1

-->
<template>
  <a-modal
    :visible="visible"
    :width="560"
    :mask-closable="false"
    @update:visible="onVisibleChange"
  >
    <template #title>
      {{ $t("credentials.title") }}
      <span v-if="slotView" class="mono drawer-sub">{{ slotView.slotId }} · {{ slotView.category }}</span>
    </template>

    <a-empty v-if="slotView && slotView.credentials === null" :description="$t('credentials.noAuth')" />
    <a-descriptions v-else-if="slotView && slotView.credentials !== null" :column="1" size="small" bordered>
      <a-descriptions-item :label="$t('credentials.connection')">

        <a-typography-paragraph copyable class="mono copyable">
          {{ secretFreeUrl(slotView) }}
        </a-typography-paragraph>
      </a-descriptions-item>
      <a-descriptions-item :label="$t('credentials.username')">
        <a-typography-paragraph copyable class="mono copyable">
          {{ slotView.credentials.username }}
        </a-typography-paragraph>
      </a-descriptions-item>
      <a-descriptions-item :label="$t('credentials.password')">
        <span class="mono">{{ revealed ? slotView.credentials.password : MASKED_PASSWORD }}</span>
        <a-link style="margin-left: 8px" data-testid="credentials-toggle-reveal" @click="revealed = !revealed">
          {{ revealed ? $t("common.hide") : $t("common.show") }}
        </a-link>
        <a-typography-paragraph
          copyable
          :copy-text="slotView.credentials.password"
          class="copyable"
          style="display: inline-flex"
        />
      </a-descriptions-item>
    </a-descriptions>

    <template #footer>
      <a-button size="small" @click="onVisibleChange(false)">{{ $t("common.close") }}</a-button>
    </template>
  </a-modal>
</template>

<script lang="ts">

export const MASKED_PASSWORD = "••••••••••••";
</script>

<script setup lang="ts">
import { ref, watch } from "vue";
import type { SlotView } from "../lib/types";
import { secretFreeUrl } from "../lib/connection";

const props = defineProps<{ visible: boolean; slotView: SlotView | null }>();
const emit = defineEmits<{ "update:visible": [visible: boolean] }>();

const revealed = ref(false);

watch(
  () => props.visible,
  (visible) => {
    if (visible) {
      revealed.value = false;
    }
  },
);

function onVisibleChange(visible: boolean): void {
  emit("update:visible", visible);
}
</script>

<style scoped>
.mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12px;
}
.copyable {
  margin-bottom: 0 !important;
  display: inline-flex;
}
.drawer-sub {
  margin-left: 10px;
  font-size: 12px;
  color: var(--color-text-3);
}
</style>
