///
/// Copyright (c) 2026 Yiting Qiang
/// SPDX-License-Identifier: BUSL-1.1
///

import { createApp } from "vue";
import { createPinia } from "pinia";
import ArcoVue from "@arco-design/web-vue";
import "@arco-design/web-vue/dist/arco.css";
import App from "./App.vue";
import router from "./router";
import { i18n } from "./i18n";
import { initTheme } from "./theme";
import "./theme.css";

initTheme();

createApp(App).use(createPinia()).use(router).use(i18n).use(ArcoVue).mount("#app");
