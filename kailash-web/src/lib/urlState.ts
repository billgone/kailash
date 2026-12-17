///
/// Copyright (c) 2026 Yiting Qiang
/// SPDX-License-Identifier: BUSL-1.1
///

import type { RouteLocationNormalizedLoaded, Router } from "vue-router";

export type QueryPatch = Record<string, string | undefined>;

export interface UrlStateHandle {

  readParam(key: string): string | undefined;

  applyQuery(patch: QueryPatch, opts?: { mode?: "replace" | "push" }): void;
}

export function useUrlState(route: RouteLocationNormalizedLoaded, router: Router): UrlStateHandle {
  function readParam(key: string): string | undefined {
    const value = route.query[key];
    return typeof value === "string" && value !== "" ? value : undefined;
  }

  function applyQuery(patch: QueryPatch, opts: { mode?: "replace" | "push" } = {}): void {

    const current = router.currentRoute.value;
    const query: Record<string, string> = {};
    for (const [key, value] of Object.entries(current.query)) {
      if (typeof value === "string" && value !== "") {
        query[key] = value;
      }
    }
    for (const [key, value] of Object.entries(patch)) {
      if (value === undefined || value === "") {
        delete query[key];
      } else {
        query[key] = value;
      }
    }
    const target = { path: current.path, query };
    if (opts.mode === "push") {
      router.push(target);
    } else {
      router.replace(target);
    }
  }

  return { readParam, applyQuery };
}
