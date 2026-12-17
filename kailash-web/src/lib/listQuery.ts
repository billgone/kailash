///
/// Copyright (c) 2026 Yiting Qiang
/// SPDX-License-Identifier: BUSL-1.1
///

export interface SlotListQuery {
  q?: string;
  categories?: string[];
  statuses?: string[];
  ownerUsernames?: string[];
  callerApps?: string[];
  callerRuns?: string[];
  page?: number;
  size?: number;
  sortField?: string;
  sortAsc?: boolean;
}

export interface SnapshotListQuery {
  q?: string;
  page?: number;
  size?: number;
  sortField?: string;
  sortAsc?: boolean;
}

export const DEFAULT_PAGE_SIZE = 20;
export const DEFAULT_SORT_FIELD = "createdAt";

export const DEFAULT_SLOT_QUERY: Required<Pick<SlotListQuery, "page" | "size" | "sortField" | "sortAsc">> &
  Pick<SlotListQuery, "q" | "categories" | "statuses" | "ownerUsernames" | "callerApps" | "callerRuns"> = {
  q: undefined,
  categories: [],
  statuses: [],
  ownerUsernames: [],
  callerApps: [],
  callerRuns: [],
  page: 1,
  size: DEFAULT_PAGE_SIZE,
  sortField: DEFAULT_SORT_FIELD,
  sortAsc: false,
};

export const DEFAULT_SNAPSHOT_QUERY: Required<
  Pick<SnapshotListQuery, "page" | "size" | "sortField" | "sortAsc">
> &
  Pick<SnapshotListQuery, "q"> = {
  q: undefined,
  page: 1,
  size: DEFAULT_PAGE_SIZE,
  sortField: DEFAULT_SORT_FIELD,
  sortAsc: false,
};

function joinList(key: string, values: string[] | undefined, parts: string[]): void {
  if (values === undefined) return;
  const nonEmpty = values.filter((v) => v !== "");
  if (nonEmpty.length > 0) {
    parts.push(`${key}=${nonEmpty.map((v) => encodeURIComponent(v)).join(",")}`);
  }
}

function appendPaging(
  query: { q?: string; page?: number; size?: number; sortField?: string; sortAsc?: boolean },
  parts: string[],
): void {
  if (query.q !== undefined && query.q !== "") {
    parts.push(`q=${encodeURIComponent(query.q)}`);
  }
  parts.push(`page=${query.page ?? 1}`);
  parts.push(`size=${query.size ?? DEFAULT_PAGE_SIZE}`);
  const field = query.sortField ?? DEFAULT_SORT_FIELD;
  parts.push(`sort=${field},${query.sortAsc ? "asc" : "desc"}`);
}

export function buildSlotParams(query: SlotListQuery): string {
  const parts: string[] = [];
  joinList("category", query.categories, parts);
  joinList("status", query.statuses, parts);
  joinList("ownerUsername", query.ownerUsernames, parts);
  joinList("callerApp", query.callerApps, parts);
  joinList("callerRun", query.callerRuns, parts);
  appendPaging(query, parts);
  return parts.join("&");
}

export function buildSnapshotParams(query: SnapshotListQuery): string {
  const parts: string[] = [];
  appendPaging(query, parts);
  return parts.join("&");
}

export function splitListParam(value: unknown): string[] {
  if (typeof value !== "string" || value === "") return [];
  return value.split(",").filter((v) => v !== "");
}

export function readStringParam(value: unknown): string | undefined {
  return typeof value === "string" && value !== "" ? value : undefined;
}

export function readNumberParam(value: unknown, fallback: number): number {
  const n = typeof value === "string" ? Number(value) : NaN;
  return Number.isFinite(n) && n > 0 ? Math.floor(n) : fallback;
}
