<!--

    Copyright (c) 2026 Yiting Qiang
    SPDX-License-Identifier: BUSL-1.1

-->
<template>
  <span class="glabel">{{ label }}</span>
  <a-tag
    v-for="option in options"
    :key="option.value"
    checkable
    :class="{ 'status-filter': option.color !== undefined }"
    :color="option.color"
    :style="option.textColor !== undefined ? { color: option.textColor } : undefined"
    :checked="modelValue.includes(option.value)"
    @check="toggle(option.value)"
  >
    {{ option.display ?? option.value }}
  </a-tag>
</template>

<script setup lang="ts">

export interface FilterOption {
  value: string;

  display?: string;

  color?: string;
  textColor?: string;
}

const props = defineProps<{ label: string; options: FilterOption[]; modelValue: string[] }>();
const emit = defineEmits<{ "update:modelValue": [values: string[]] }>();

function toggle(value: string): void {
  emit(
    "update:modelValue",
    props.modelValue.includes(value)
      ? props.modelValue.filter((v) => v !== value)
      : [...props.modelValue, value],
  );
}
</script>

<style scoped>
.glabel {
  font-size: 12px;
  color: var(--color-text-3);
  margin-right: 2px;
}
:deep(.arco-tag) {
  cursor: pointer;
}
:deep(.arco-tag-checkable:not(.arco-tag-checked)) {
  background: transparent;
  border: 1px solid var(--color-border-2);
  color: var(--color-text-2);
}
:deep(.arco-tag-checkable.status-filter) {
  border: 1px solid transparent;
}
:deep(.arco-tag-checkable.status-filter.arco-tag-checked) {
  border-color: currentColor;
  font-weight: 600;
}
</style>
