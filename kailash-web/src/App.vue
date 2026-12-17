<!--

    Copyright (c) 2026 Yiting Qiang
    SPDX-License-Identifier: BUSL-1.1

-->
<template>

  <a-config-provider :locale="arcoLocale">
    <div class="page">
      <TopNav v-if="showNav" />
      <router-view />
    </div>
  </a-config-provider>
</template>

<script setup lang="ts">
import { computed } from "vue";
import { useRoute } from "vue-router";
import TopNav from "./components/TopNav.vue";
import { arcoLocale } from "./i18n/arcoLocale";

const route = useRoute();
const showNav = computed(() => route.name !== "login");
</script>

<style scoped>
.page {
  min-height: 100vh;
  position: relative;
  overflow: hidden;
  background: var(--color-bg-2);
  color: var(--color-text-1);
  font-size: 13px;
}
</style>
