<!--

    Copyright (c) 2026 Yiting Qiang
    SPDX-License-Identifier: BUSL-1.1

-->
<template>
  <a-modal
    :visible="visible"
    :title="$t('profile.title')"
    :width="440"
    :mask-closable="false"
    @update:visible="onVisibleChange"
  >
    <a-tabs v-model:active-key="activeTab">

      <a-tab-pane key="info" :title="$t('profile.tabs.info')">
        <a-form :model="infoForm" layout="vertical" size="small">
          <a-form-item :label="$t('profile.username')" required>
            <a-input v-model="infoForm.username" data-testid="profile-username" />
          </a-form-item>
          <a-form-item :label="$t('profile.nickName')" required>
            <a-input v-model="infoForm.nickName" data-testid="profile-nickname" />
          </a-form-item>
          <a-form-item :label="$t('profile.role')">
            <a-tag size="small" color="arcoblue">{{ user?.role ?? "—" }}</a-tag>
            <span class="muted-note">{{ $t("profile.roleNote") }}</span>
          </a-form-item>
        </a-form>
      </a-tab-pane>

      <a-tab-pane key="password" :title="$t('profile.tabs.password')">
        <a-form :model="passwordForm" layout="vertical" size="small">
          <a-form-item :label="$t('profile.currentPassword')" required>
            <a-input-password v-model="passwordForm.old" data-testid="profile-old-password" />
          </a-form-item>
          <a-form-item :label="$t('profile.newPassword')" required>
            <a-input-password v-model="passwordForm.next" data-testid="profile-new-password" />
          </a-form-item>
          <a-form-item :label="$t('profile.confirmPassword')" required>
            <a-input-password v-model="passwordForm.confirm" data-testid="profile-confirm-password" />
            <template v-if="confirmMismatch" #extra>
              <span class="form-error">{{ $t("profile.confirmPasswordMismatch") }}</span>
            </template>
          </a-form-item>
        </a-form>
      </a-tab-pane>
    </a-tabs>
    <template #footer>
      <a-button size="small" data-testid="profile-cancel" @click="onVisibleChange(false)">
        {{ $t("common.cancel") }}
      </a-button>
      <a-button
        v-if="activeTab === 'info'"
        type="primary"
        size="small"
        data-testid="profile-save-info"
        :disabled="!canSaveInfo"
        @click="handleSaveInfo"
      >{{ $t("common.save") }}</a-button>
      <a-button
        v-else
        type="primary"
        size="small"
        data-testid="profile-save-password"
        :disabled="!canSavePassword"
        @click="handleSavePassword"
      >{{ $t("common.save") }}</a-button>
    </template>
  </a-modal>
</template>

<script setup lang="ts">
import { computed, reactive, ref, watch } from "vue";
import type { AuthUser } from "../api/auth";

const props = defineProps<{ visible: boolean; user: AuthUser | null }>();
const emit = defineEmits<{
  "update:visible": [visible: boolean];
  saveProfile: [payload: { username: string; nickName: string }];
  savePassword: [payload: { oldPassword: string; newPassword: string }];
}>();

const activeTab = ref<"info" | "password">("info");
const infoForm = reactive({ username: "", nickName: "" });
const passwordForm = reactive({ old: "", next: "", confirm: "" });

watch(
  () => props.visible,
  (visible) => {
    if (visible) {
      activeTab.value = "info";
      infoForm.username = props.user?.username ?? "";
      infoForm.nickName = props.user?.nickName ?? "";
      passwordForm.old = "";
      passwordForm.next = "";
      passwordForm.confirm = "";
    }
  },
  { immediate: true },
);

const canSaveInfo = computed(() => infoForm.username !== "" && infoForm.nickName !== "");

const confirmMismatch = computed(
  () => passwordForm.confirm !== "" && passwordForm.next !== passwordForm.confirm,
);
const canSavePassword = computed(
  () =>
    passwordForm.old !== "" &&
    passwordForm.next !== "" &&
    passwordForm.confirm !== "" &&
    !confirmMismatch.value,
);

function handleSaveInfo(): void {
  if (!canSaveInfo.value) return;
  emit("saveProfile", { username: infoForm.username, nickName: infoForm.nickName });
  onVisibleChange(false);
}

function handleSavePassword(): void {
  if (!canSavePassword.value) return;
  emit("savePassword", {
    oldPassword: passwordForm.old,
    newPassword: passwordForm.next,
  });
  onVisibleChange(false);
}

function onVisibleChange(visible: boolean): void {
  emit("update:visible", visible);
}
</script>

<style scoped>
.muted-note {
  font-size: 12px;
  color: var(--color-text-3);
}
.form-error {
  font-size: 12px;
  color: rgb(var(--danger-6));
}
</style>
