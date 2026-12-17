///
/// Copyright (c) 2026 Yiting Qiang
/// SPDX-License-Identifier: BUSL-1.1
///

import { ref } from "vue";

const THEME_STORAGE_KEY = "kailash_theme";

export const dark = ref(true);

function applyTheme(isDark: boolean): void {
  if (isDark) {
    document.body.setAttribute("arco-theme", "dark");
  } else {
    document.body.removeAttribute("arco-theme");
  }
}

function persistTheme(isDark: boolean): void {
  applyTheme(isDark);
  localStorage.setItem(THEME_STORAGE_KEY, isDark ? "dark" : "light");
}

export function initTheme(): void {
  const stored = localStorage.getItem(THEME_STORAGE_KEY);
  if (stored === "dark" || stored === "light") {
    dark.value = stored === "dark";
  } else {

    dark.value = !window.matchMedia("(prefers-color-scheme: light)").matches;
  }
  applyTheme(dark.value);
}

export function toggleTheme(): void {
  dark.value = !dark.value;
  persistTheme(dark.value);
}
