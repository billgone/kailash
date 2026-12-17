<!--

    Copyright (c) 2026 Yiting Qiang
    SPDX-License-Identifier: BUSL-1.1

-->
<template>
  <header class="topbar">
    <div class="brand">
      <BrandLogo class="logo" />
      <span class="name">Kailash</span>
    </div>
    <nav class="nav">
      <router-link to="/slots">{{ $t("nav.slots") }}</router-link>
      <router-link to="/snapshots">{{ $t("nav.snapshots") }}</router-link>

      <router-link to="/usage">{{ $t("nav.usage") }}</router-link>
      <router-link to="/slot-stats">{{ $t("nav.slotStats") }}</router-link>

      <router-link to="/instances">{{ $t("nav.instances") }}</router-link>

      <router-link v-if="authStore.isRoot" to="/categories">{{ $t("nav.categories") }}</router-link>
      <router-link v-if="authStore.isRoot" to="/users">{{ $t("nav.users") }}</router-link>
      <router-link v-if="authStore.isRoot" to="/audit">{{ $t("nav.audit") }}</router-link>
    </nav>
    <div class="spacer" />
    <div class="tools">
      <a-select :model-value="locale" size="small" style="width: 96px" @change="onLocaleChange">
        <a-option value="zh-CN">中文</a-option>
        <a-option value="en-US">English</a-option>
      </a-select>
      <a-button size="small" shape="circle" @click="toggleTheme">
        <icon-sun v-if="dark" />
        <icon-moon v-else />
      </a-button>
      <a-dropdown>
        <a-tooltip :content="authStore.user?.username ?? ''">
          <span class="user">
            {{ authStore.user?.nickName ?? "—" }}
            <a-tag v-if="authStore.user" size="small" color="arcoblue">{{ authStore.user.role }}</a-tag>
          </span>
        </a-tooltip>
        <template #content>
          <a-doption @click="profileVisible = true">{{ $t("user.profile") }}</a-doption>
          <a-doption @click="handleLogout">{{ $t("user.logout") }}</a-doption>
        </template>
      </a-dropdown>
    </div>
    <ProfileDialog
      v-model:visible="profileVisible"
      :user="authStore.user"
      @save-profile="onProfileSave"
      @save-password="onPasswordSave"
    />
  </header>
</template>

<script setup lang="ts">
import { computed, ref } from "vue";
import { useRouter } from "vue-router";
import { useI18n } from "vue-i18n";
import { Message } from "@arco-design/web-vue";
import { IconSun, IconMoon } from "@arco-design/web-vue/es/icon";
import ProfileDialog from "./ProfileDialog.vue";
import BrandLogo from "./BrandLogo.vue";
import { useAuthStore } from "../stores/auth";
import { getLocale, setLocale } from "../i18n";
import { dark, toggleTheme } from "../theme";
import { api, notifyApiError } from "../api/client";

const authStore = useAuthStore();
const router = useRouter();
const { t } = useI18n();

const locale = computed(() => getLocale());
const profileVisible = ref(false);

type SelectValue = string | number | boolean | Record<string, unknown> | (string | number | boolean | Record<string, unknown>)[];

function onLocaleChange(value: SelectValue): void {
  if (value === "zh-CN" || value === "en-US") {
    setLocale(value);
  }
}

async function handleLogout(): Promise<void> {
  try {
    await authStore.logout();
  } catch (e) {

    await notifyApiError(e);
  }
  void router.push({ name: "login" });
}

async function onProfileSave(payload: { username: string; nickName: string }): Promise<void> {
  try {
    await api.users.updateOwnProfile({ updateOwnProfileRequest: payload });
    await authStore.fetchMe();
    Message.success(t("common.saved"));
  } catch (e) {
    await notifyApiError(e);
  }
}

async function onPasswordSave(payload: { oldPassword: string; newPassword: string }): Promise<void> {
  try {
    await api.users.changeOwnPassword({
      changeOwnPasswordRequest: { oldPassword: payload.oldPassword, newPassword: payload.newPassword },
    });
    Message.success(t("common.saved"));
  } catch (e) {
    await notifyApiError(e);
  }
}
</script>

<style scoped>
.topbar {
  position: relative;
  z-index: 1;
  display: flex;
  align-items: center;
  height: 44px;
  padding: 0 20px;
  gap: 24px;
  background: var(--kailash-topbar);
  border-bottom: 1px solid var(--color-border-2);
}
.brand { display: flex; align-items: center; gap: 8px; }
.brand .logo { display: block; width: 22px; height: 22px; }
.brand .name { font-size: 14px; font-weight: 600; letter-spacing: .02em; }
.nav { display: flex; gap: 4px; }
.nav a { padding: 5px 12px; border-radius: 4px; font-size: 13px; cursor: pointer; color: var(--color-text-2); text-decoration: none; }
.nav a.router-link-exact-active { font-weight: 500; color: rgb(var(--primary-6)); background: var(--color-fill-3); }
.spacer { flex: 1; }
.tools { display: flex; align-items: center; gap: 12px; }
.user { cursor: pointer; font-weight: 500; display: inline-flex; align-items: center; gap: 4px; }
</style>
