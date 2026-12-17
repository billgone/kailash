<!--

    Copyright (c) 2026 Yiting Qiang
    SPDX-License-Identifier: BUSL-1.1

-->
<template>
  <img class="kailash-logo" :src="logoSource" alt="" aria-hidden="true" />
</template>

<script setup lang="ts">

const logoSource = `${import.meta.env.BASE_URL}kailash-logo-color.svg`;
</script>
