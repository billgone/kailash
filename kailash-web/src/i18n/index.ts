///
/// Copyright (c) 2026 Yiting Qiang
/// SPDX-License-Identifier: BUSL-1.1
///

import { createI18n } from "vue-i18n";
import zhCN from "./locales/zh-CN";
import enUS from "./locales/en-US";

export type SupportedLocale = "zh-CN" | "en-US";

const LOCALE_STORAGE_KEY = "kailash_locale";

function getStoredLocale(): SupportedLocale {
  const stored = localStorage.getItem(LOCALE_STORAGE_KEY);
  return stored === "en-US" ? "en-US" : "zh-CN";
}

export const i18n = createI18n({
  legacy: false,
  locale: getStoredLocale(),
  fallbackLocale: "zh-CN",
  messages: {
    "zh-CN": zhCN,
    "en-US": enUS,
  },
});

document.documentElement.setAttribute("lang", getStoredLocale());

export function setLocale(locale: SupportedLocale): void {
  i18n.global.locale.value = locale;
  localStorage.setItem(LOCALE_STORAGE_KEY, locale);
  document.documentElement.setAttribute("lang", locale);
}

export function getLocale(): SupportedLocale {
  return i18n.global.locale.value as SupportedLocale;
}
