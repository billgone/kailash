///
/// Copyright (c) 2026 Yiting Qiang
/// SPDX-License-Identifier: BUSL-1.1
///

import { computed, type ComputedRef } from "vue";
import type { ArcoLang } from "@arco-design/web-vue/es/locale/interface";
import zhCN from "@arco-design/web-vue/es/locale/lang/zh-cn";
import enUS from "@arco-design/web-vue/es/locale/lang/en-us";
import { i18n, type SupportedLocale } from "./index";

const ARCO_LOCALES: Record<SupportedLocale, ArcoLang> = {
  "zh-CN": zhCN,
  "en-US": enUS,
};

export const arcoLocale: ComputedRef<ArcoLang> = computed(
  () => ARCO_LOCALES[i18n.global.locale.value as SupportedLocale],
);
