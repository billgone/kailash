///
/// Copyright (c) 2026 Yiting Qiang
/// SPDX-License-Identifier: BUSL-1.1
///

import { defineConfig } from "vitest/config";
import vue from "@vitejs/plugin-vue";
import path from "node:path";
import { fileURLToPath } from "node:url";

const projectDir = path.dirname(fileURLToPath(import.meta.url));

export default defineConfig({
  plugins: [vue()],
  resolve: {
    alias: {
      "@brand": path.resolve(projectDir, "../brand"),
    },
  },
  server: {
    fs: {
      allow: [path.resolve(projectDir, "..")],
    },
  },
  test: {
    environment: "jsdom",
    include: ["src/**/__tests__/*.spec.ts"],
    passWithNoTests: true,

    testTimeout: 30000,
    coverage: {
      provider: "v8",

      reportsDirectory: "target/coverage",

      thresholds: {
        statements: 25.24,
        branches: 24.19,
        functions: 23.32,
        lines: 26.47,
      },
    },
  },
});
