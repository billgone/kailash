///
/// Copyright (c) 2026 Yiting Qiang
/// SPDX-License-Identifier: BUSL-1.1
///

import type {
  CategoryInfo,
  InstanceDescriptor,
  LatestHour,
  PagedModelSlotView,
  PagedModelSnapshot,
  PageMetadata,
  SlotStatsHourlyPage,
  SlotStatsSamplePage,
  SlotStatsHourly,
  SlotStatsSample,
  UsageSummaryPage,
  UsageSummaryView as GenUsageSummaryView,
  SlotView as GenSlotView,
  Snapshot as GenSnapshot,
  UserResponse,
} from "kailash-client-ts";
import type {
  CategoryView,
  InstanceView,
  LatestHourView,
  PageView,
  SlotConnection,
  SlotCredentials,
  SlotStatsHourlyRow,
  SlotStatsSampleRow,
  SlotView,
  SnapshotView,
  UsageSummaryRow,
  UserView,
} from "../lib/types";

function connectionOf(slot: GenSlotView): SlotConnection | null {
  const raw = (slot as { connection?: unknown }).connection;
  return raw === undefined || raw === null ? null : (raw as SlotConnection);
}

function urlsOf(slot: GenSlotView): Record<string, string> {
  const raw = (slot as { urls?: unknown }).urls;
  return raw === undefined || raw === null ? {} : { ...raw };
}

function iso(d: Date | undefined): string {
  return d === undefined ? "" : d.toISOString();
}

function toCredentials(slot: GenSlotView): SlotCredentials | null {
  const c = slot.credentials;
  if (c === undefined || c === null) {
    return null;
  }
  return {
    username: c.username ?? "",
    password: c.password ?? c.token ?? "",
  };
}

export function toViewSlot(slot: GenSlotView): SlotView {
  return {
    slotId: slot.slotId ?? "",
    category: slot.category ?? "",
    resourceName: slot.resourceName ?? "",
    connection: connectionOf(slot),
    urls: urlsOf(slot),
    credentials: toCredentials(slot),
    status: (slot.status ?? "FAILED") as SlotView["status"],
    expiresAt: iso(slot.expiresAt),
    ownerUsername: slot.ownerUsername ?? "",
    ownerNickName: slot.ownerNickName ?? "",
    callerApp: slot.callerApp ?? "",
    callerRun: slot.callerRun ?? "",
    createdAt: iso(slot.createdAt),
  };
}

export function toViewSnapshot(snap: GenSnapshot): SnapshotView {
  return {
    snapshotId: snap.snapshotId ?? "",
    slotId: snap.slotId ?? "",
    createdAt: iso(snap.createdAt),
    sizeBytes: snap.sizeBytes ?? null,
  };
}

function toPageMeta(page: PageMetadata | undefined): PageView<unknown>["page"] {
  return {
    number: (page?.number ?? 0) + 1,
    size: page?.size ?? 20,
    totalElements: page?.totalElements ?? 0,
    totalPages: page?.totalPages ?? 0,
  };
}

export function toSlotsPage(model: PagedModelSlotView): PageView<SlotView> {
  return {
    content: (model.content ?? []).map(toViewSlot),
    page: toPageMeta(model.page),
  };
}

export function toSnapshotsPage(model: PagedModelSnapshot): PageView<SnapshotView> {
  return {
    content: (model.content ?? []).map(toViewSnapshot),
    page: toPageMeta(model.page),
  };
}

export function toViewCategory(info: CategoryInfo): CategoryView {
  return {
    category: info.category ?? "",
    enabled: info.enabled ?? false,
    supportedVersions: info.supportedVersions ?? [],
    sdkVersion: info.sdkVersion ?? "",
  };
}

export function toViewInstance(d: InstanceDescriptor): InstanceView {
  return {
    name: d.name ?? "",
    category: d.category ?? "",
    version: d.version ?? "",
    healthy: d.healthy ?? null,
    lastProbedAt: iso(d.lastProbedAt),
    gauges: d.gauges === undefined || d.gauges === null ? null : { ...d.gauges },
    lastProbeDetail: d.lastProbeDetail ?? null,
    activeSlots: d.activeSlots ?? null,
    capacity: d.capacity ?? null,
  };
}

export function toViewUser(user: UserResponse): UserView {
  return {
    id: user.id ?? "",
    username: user.username ?? "",
    nickName: user.nickName ?? "",
    role: (user.role === "ROOT" || user.role === "AGENT" ? user.role : "USER") as UserView["role"],
    createdAt: iso(user.createdAt),
  };
}

function toStatsPageMeta(
  page: number | undefined,
  size: number | undefined,
  total: number | undefined,
): PageView<unknown>["page"] {
  const pageSize = size ?? 20;
  const totalElements = total ?? 0;
  return {
    number: (page ?? 0) + 1,
    size: pageSize,
    totalElements,
    totalPages: pageSize > 0 ? Math.ceil(totalElements / pageSize) : 0,
  };
}

export function toSlotStatsSampleRow(sample: SlotStatsSample): SlotStatsSampleRow {
  return {
    slotId: sample.slotId ?? "",
    category: sample.category ?? "",
    owner: sample.owner ?? "",
    agentId: sample.agentId ?? "",
    sampledAt: iso(sample.sampledAt),

    docCount: sample.docCount ?? null,
    sizeBytes: sample.sizeBytes ?? null,
  };
}

export function toSlotStatsSamplePage(model: SlotStatsSamplePage): PageView<SlotStatsSampleRow> {
  return {
    content: (model.items ?? []).map(toSlotStatsSampleRow),
    page: toStatsPageMeta(model.page, model.size, model.total),
  };
}

export function toSlotStatsHourlyRow(row: SlotStatsHourly): SlotStatsHourlyRow {
  return {
    hourBucket: iso(row.hourBucket),
    category: row.category ?? "",
    owner: row.owner ?? "",
    agentId: row.agentId ?? "",

    slotCount: row.slotCount ?? null,
    sampleCount: row.sampleCount ?? null,
    docCountLastSum: row.docCountLastSum ?? null,
    docCountMax: row.docCountMax ?? null,
  };
}

export function toSlotStatsHourlyPage(model: SlotStatsHourlyPage): PageView<SlotStatsHourlyRow> {
  return {
    content: (model.items ?? []).map(toSlotStatsHourlyRow),
    page: toStatsPageMeta(model.page, model.size, model.total),
  };
}

function toLatestHour(latest: LatestHour | undefined): LatestHourView | null {
  if (latest === undefined || latest === null) {
    return null;
  }
  return {
    hourBucket: iso(latest.hourBucket),
    categories: (latest.categories ?? []).map((item) => ({
      category: item.category ?? "",
      docCountLastSum: item.docCountLastSum ?? null,
    })),
  };
}

export function toUsageSummaryRow(row: GenUsageSummaryView): UsageSummaryRow {
  return {
    ownerUserId: row.ownerUserId ?? "",

    username: row.username ?? "",
    acquireCount: row.acquireCount ?? 0,
    acquireFailureCount: row.acquireFailureCount ?? 0,
    releaseCount: row.releaseCount ?? 0,
    avgLifetimeMs: row.avgLifetimeMs ?? 0,
    maxLifetimeMs: row.maxLifetimeMs ?? 0,
    totalLifetimeMs: row.totalLifetimeMs ?? 0,
    snapshotCount: row.snapshotCount ?? 0,

    snapshotBytesTotal: row.snapshotBytesTotal ?? null,
    latestHour: toLatestHour(row.latestHour),
  };
}

export function toUsageSummaryPage(model: UsageSummaryPage): PageView<UsageSummaryRow> {
  return {
    content: (model.items ?? []).map(toUsageSummaryRow),
    page: toStatsPageMeta(model.page, model.size, model.total),
  };
}
