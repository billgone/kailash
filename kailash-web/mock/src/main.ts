///
/// Copyright (c) 2026 Yiting Qiang
/// SPDX-License-Identifier: BUSL-1.1
///

import { createApp } from "vue";
import ArcoVue from "@arco-design/web-vue";
import "@arco-design/web-vue/dist/arco.css";
import "./theme.css";
import App from "./App.vue";

const theme = new URLSearchParams(location.search).get("theme");
if (theme !== "light") {
  document.body.setAttribute("arco-theme", "dark");
}

createApp(App).use(ArcoVue).mount("#app");
