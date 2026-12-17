///
/// Copyright (c) 2026 Yiting Qiang
/// SPDX-License-Identifier: BUSL-1.1
///

import { defineConfig } from "vite";
import vue from "@vitejs/plugin-vue";
import path from "node:path";
import { fileURLToPath } from "node:url";

const projectDir = path.dirname(fileURLToPath(import.meta.url));

export default defineConfig({
  plugins: [vue()],
  base: "./",

  publicDir: path.resolve(projectDir, "../brand"),
  resolve: {
    alias: {
      "@brand": path.resolve(projectDir, "../brand"),
    },
  },
  server: {
    proxy: {
      "/api": "http://localhost:18080",
    },

    fs: {
      allow: [path.resolve(projectDir, "..")],
    },
  },
});
