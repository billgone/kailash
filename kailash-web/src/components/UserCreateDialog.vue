<!--

    Copyright (c) 2026 Yiting Qiang
    SPDX-License-Identifier: BUSL-1.1

-->
<template>
  <a-modal
    :visible="visible"
    :title="$t('users.createUserTitle')"
    :width="440"
    :mask-closable="false"
    @update:visible="onVisibleChange"
  >
    <a-form ref="formRef" :model="form" :rules="rules" layout="vertical" size="small">
      <a-form-item :label="$t('users.form.username')" field="username" required>
        <a-input v-model="form.username" class="mono" data-testid="user-create-username" />
      </a-form-item>
      <a-form-item :label="$t('users.form.nickName')" field="nickName" required>
        <a-input v-model="form.nickName" data-testid="user-create-nickname" />
      </a-form-item>
      <a-form-item :label="$t('users.form.password')" field="password" required>
        <a-input-password v-model="form.password" data-testid="user-create-password" />
      </a-form-item>
      <a-form-item :label="$t('users.form.role')" field="role" required>
        <a-select v-model="form.role" data-testid="user-create-role">
          <a-option value="USER">USER</a-option>
          <a-option value="ROOT">ROOT</a-option>
        </a-select>
      </a-form-item>
    </a-form>
    <template #footer>
      <a-button size="small" data-testid="user-create-cancel" @click="onVisibleChange(false)">
        {{ $t("common.cancel") }}
      </a-button>
      <a-button
        type="primary"
        size="small"
        data-testid="user-create-submit"
        :loading="submitting"
        @click="handleSubmit"
      >{{ $t("common.create") }}</a-button>
    </template>
  </a-modal>
</template>

<script setup lang="ts">
import { computed, reactive, ref, watch } from "vue";
import { useI18n } from "vue-i18n";
import type { FieldRule, FormInstance } from "@arco-design/web-vue";

const props = defineProps<{ visible: boolean }>();
const emit = defineEmits<{
  "update:visible": [visible: boolean];
  create: [payload: { username: string; nickName: string; password: string; role: "ROOT" | "USER" }];
}>();

const { t } = useI18n();
const formRef = ref<FormInstance>();
const submitting = ref(false);

const form = reactive({
  username: "",
  nickName: "",
  password: "",
  role: "USER" as "ROOT" | "USER",
});

watch(
  () => props.visible,
  (visible) => {
    if (visible) {
      Object.assign(form, { username: "", nickName: "", password: "", role: "USER" });
      formRef.value?.clearValidate();
      submitting.value = false;
    }
  },
);

const rules = computed<Record<string, FieldRule[]>>(() => ({
  username: [{ required: true, message: t("users.form.usernameRequired") }],
  nickName: [{ required: true, message: t("users.form.nickNameRequired") }],
  password: [
    { required: true, message: t("users.form.passwordRequired") },
    { minLength: 8, message: t("users.form.passwordTooShort") },
  ],
  role: [{ required: true, message: t("users.form.role") }],
}));

async function handleSubmit(): Promise<void> {
  if (submitting.value) return;
  submitting.value = true;
  const errors = await formRef.value?.validate();
  if (errors) {
    submitting.value = false;
    return;
  }
  emit("create", {
    username: form.username,
    nickName: form.nickName,
    password: form.password,
    role: form.role,
  });
  onVisibleChange(false);
}

function onVisibleChange(visible: boolean): void {
  emit("update:visible", visible);
}
</script>
