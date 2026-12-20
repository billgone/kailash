<!--

    Copyright (c) 2026 Yiting Qiang
    SPDX-License-Identifier: BUSL-1.1

-->
<template>
  <div class="login-split">
    <div class="brand-pane">
      <div class="brand-inner">
        <BrandLogo class="logo" />
        <div class="brand-name">Kailash</div>
        <div class="brand-tagline">{{ $t("login.tagline") }}</div>
      </div>

      <svg class="brand-ridge" viewBox="0 0 480 120" preserveAspectRatio="xMidYMax meet" aria-hidden="true">
        <defs>
          <linearGradient id="brand-ridge-glow" x1="0" y1="0" x2="0" y2="1">
            <stop offset="0" style="stop-color: var(--kailash-glow-top)"/>
            <stop offset="0.5" style="stop-color: var(--kailash-glow-mid)"/>
            <stop offset="1" style="stop-color: var(--kailash-glow-base)"/>
          </linearGradient>
        </defs>
        <path d="M-10 118 Q60 70 110 96 Q160 118 210 78 Q240 52 268 80 Q300 112 340 88 Q400 50 430 92 Q460 120 500 100"
              fill="none" style="stroke: url(#brand-ridge-glow)" stroke-width="1.6" opacity="0.35" stroke-linejoin="round"/>
        <path d="M-10 118 Q80 90 140 104 Q200 118 260 96 Q320 74 380 104 Q430 122 500 108"
              fill="none" style="stroke: url(#brand-ridge-glow)" stroke-width="1.1" opacity="0.2" stroke-linejoin="round"/>
      </svg>
    </div>
    <div class="form-pane">

      <div v-if="authStore.mode === 'local'" class="login-box">
        <div class="login-heading">{{ $t("login.title") }}</div>
        <a-form :model="form" :rules="rules" layout="vertical" style="width: 300px" @submit-success="handleSubmit">
          <a-form-item :label="$t('login.username')" field="username">
            <a-input v-model="form.username" size="large" />
          </a-form-item>
          <a-form-item :label="$t('login.password')" field="password">
            <a-input-password v-model="form.password" size="large" />
          </a-form-item>
          <a-button type="primary" long size="large" html-type="submit" :loading="loading">
            {{ $t("login.submit") }}
          </a-button>
        </a-form>
        <div class="login-tools">
          <a-link @click="toggleTheme"><icon-sun v-if="dark" /><icon-moon v-else /></a-link>
        </div>
      </div>

      <div v-else-if="authStore.mode === 'external'" class="login-box">
        <div class="login-heading">{{ $t("login.title") }}</div>
        <a-button type="primary" long size="large" :loading="oidcLoading" @click="handleOidcLogin">
          {{ $t("login.oidcSubmit") }}
        </a-button>
        <div class="login-tools">
          <a-link @click="toggleTheme"><icon-sun v-if="dark" /><icon-moon v-else /></a-link>
        </div>
      </div>

      <div v-else class="login-box">
        <div class="login-heading">{{ $t("login.title") }}</div>
        <a-spin v-if="probing" :tip="$t('login.probing')" style="width: 300px; padding: 24px 0" />
        <a-result v-else status="warning" :title="$t('login.probeFailed')">
          <template #extra>
            <a-button type="primary" @click="probe">{{ $t("login.retry") }}</a-button>
          </template>
        </a-result>
        <div class="login-tools">
          <a-link @click="toggleTheme"><icon-sun v-if="dark" /><icon-moon v-else /></a-link>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from "vue";
import { useRouter } from "vue-router";
import { useI18n } from "vue-i18n";
import type { FieldRule } from "@arco-design/web-vue";
import { Message } from "@arco-design/web-vue";
import { IconSun, IconMoon } from "@arco-design/web-vue/es/icon";
import BrandLogo from "../components/BrandLogo.vue";
import { dark, toggleTheme } from "../theme";
import { useAuthStore } from "../stores/auth";

const router = useRouter();
const { t } = useI18n();
const authStore = useAuthStore();

const form = reactive({ username: "", password: "" });
const loading = ref(false);
const oidcLoading = ref(false);
const probing = ref(false);

const rules = computed<Record<string, FieldRule[]>>(() => ({
  username: [{ required: true, message: t("login.usernameRequired") }],
  password: [{ required: true, message: t("login.passwordRequired") }],
}));

async function probe(): Promise<void> {
  probing.value = true;
  try {
    await authStore.probeAuthMode();
  } finally {
    probing.value = false;
  }
}

onMounted(() => {
  void probe();
});

async function handleSubmit(): Promise<void> {
  loading.value = true;
  try {
    await authStore.login(form.username, form.password);
    void router.push({ name: "slots" });
  } catch (e) {
    Message.error(t("login.loginFailed", { message: e instanceof Error ? e.message : String(e) }));
  } finally {
    loading.value = false;
  }
}

async function handleOidcLogin(): Promise<void> {
  oidcLoading.value = true;
  try {
    await authStore.oidcLogin();

  } catch (e) {
    oidcLoading.value = false;
    Message.error(t("login.oidcFailed", { message: e instanceof Error ? e.message : String(e) }));
  }
}
</script>

<style scoped>
.login-split { min-height: 100vh; display: flex; }
.brand-pane {
  flex: 0 0 44%; position: relative; overflow: hidden;
  background: var(--color-bg-3); border-right: 1px solid var(--color-border-2);
  display: flex; align-items: center; justify-content: center;
}
.brand-inner { text-align: center; margin-bottom: 15vh; }
.logo { display: block; width: 64px; height: 64px; margin: 0 auto; }
.brand-name { font-size: 28px; font-weight: 600; letter-spacing: .03em; margin-top: 14px; }
.brand-tagline { font-size: 13px; color: var(--color-text-3); margin-top: 6px; }
.brand-ridge { position: absolute; bottom: 0; left: 0; width: 100%; height: 120px; }
.form-pane { flex: 1; display: flex; align-items: center; justify-content: center; position: relative; }
.login-box { display: flex; flex-direction: column; gap: 18px; }
.login-heading { font-size: 20px; font-weight: 600; }
.login-tools { position: absolute; top: 16px; right: 20px; }
@media (max-width: 900px) {
  .login-split { flex-direction: column; }
  .brand-pane { flex: none; padding: 48px 0 100px; border-right: none; border-bottom: 1px solid var(--color-border-2); }
  .brand-inner { margin-bottom: 0; }
}
</style>
