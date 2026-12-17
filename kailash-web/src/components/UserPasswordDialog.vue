<!--

    Copyright (c) 2026 Yiting Qiang
    SPDX-License-Identifier: BUSL-1.1

-->
<template>
  <a-modal
    :visible="visible"
    :title="$t('users.changePasswordTitle', { username: user?.username ?? '' })"
    :width="440"
    :mask-closable="false"
    @update:visible="onVisibleChange"
  >
    <a-form ref="formRef" :model="form" :rules="rules" layout="vertical" size="small">
      <a-form-item :label="$t('users.form.newPassword')" field="newPassword" required>
        <a-input-password v-model="form.newPassword" data-testid="user-password-new" />
      </a-form-item>
      <a-form-item :label="$t('users.form.confirmPassword')" field="confirmPassword" required>
        <a-input-password v-model="form.confirmPassword" data-testid="user-password-confirm" />
      </a-form-item>
    </a-form>
    <template #footer>
      <a-button size="small" data-testid="user-password-cancel" @click="onVisibleChange(false)">
        {{ $t("common.cancel") }}
      </a-button>
      <a-button
        type="primary"
        size="small"
        data-testid="user-password-submit"
        :loading="submitting"
        @click="handleSubmit"
      >{{ $t("common.save") }}</a-button>
    </template>
  </a-modal>
</template>

<script setup lang="ts">
import { computed, reactive, ref, watch } from "vue";
import { useI18n } from "vue-i18n";
import type { FieldRule, FormInstance } from "@arco-design/web-vue";
import type { UserView } from "../lib/types";

const props = defineProps<{ visible: boolean; user: UserView | null }>();
const emit = defineEmits<{
  "update:visible": [visible: boolean];
  save: [payload: { id: string; newPassword: string }];
}>();

const { t } = useI18n();
const formRef = ref<FormInstance>();
const submitting = ref(false);

const form = reactive({ newPassword: "", confirmPassword: "" });

watch(
  () => props.visible,
  (visible) => {
    if (visible) {
      Object.assign(form, { newPassword: "", confirmPassword: "" });
      formRef.value?.clearValidate();
      submitting.value = false;
    }
  },
);

const rules = computed<Record<string, FieldRule[]>>(() => ({
  newPassword: [
    { required: true, message: t("users.form.newPasswordRequired") },
    { minLength: 8, message: t("users.form.passwordTooShort") },
  ],
  confirmPassword: [
    {
      required: true,
      message: t("users.form.confirmPasswordMismatch"),
    },
    {
      validator: (value: unknown, callback: (error?: string) => void) => {
        callback(value === form.newPassword ? undefined : t("users.form.confirmPasswordMismatch"));
      },
    },
  ],
}));

async function handleSubmit(): Promise<void> {
  if (submitting.value) return;
  submitting.value = true;
  const errors = await formRef.value?.validate();
  if (errors) {
    submitting.value = false;
    return;
  }
  emit("save", { id: props.user?.id ?? "", newPassword: form.newPassword });
  onVisibleChange(false);
}

function onVisibleChange(visible: boolean): void {
  emit("update:visible", visible);
}
</script>
