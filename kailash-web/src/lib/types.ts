///
/// Copyright (c) 2026 Yiting Qiang
/// SPDX-License-Identifier: BUSL-1.1
///

export type SlotStatus = "PROVISIONED" | "ALLOCATED" | "FAILED";

export interface SlotCredentials {
  username: string;
  password: string;
}

export interface SlotConnection {
  category: string;
  scheme?: string | null;
  host?: string | null;
  port?: number | null;
  [extension: string]: unknown;
}

export interface SlotView {
  slotId: string;
  category: string;
  resourceName: string;
  connection: SlotConnection | null;
  urls: Record<string, string>;
  credentials: SlotCredentials | null;
  status: SlotStatus;
  expiresAt: string;
  ownerUsername: string;
  ownerNickName: string;
  callerApp: string;
  callerRun: string;
  createdAt: string;
}

export interface SnapshotView {
  snapshotId: string;
  slotId: string;
  createdAt: string;

  sizeBytes: number | null;
}

export interface SlotStatsSampleRow {
  slotId: string;
  category: string;
  owner: string;
  agentId: string;
  sampledAt: string;
  docCount: number | null;
  sizeBytes: string | null;
}

export interface SlotStatsHourlyRow {
  hourBucket: string;
  category: string;
  owner: string;
  agentId: string;
  slotCount: number | null;
  sampleCount: number | null;
  docCountLastSum: number | null;
  docCountMax: number | null;
}

export interface LatestHourView {
  hourBucket: string;
  categories: Array<{ category: string; docCountLastSum: number | null }>;
}

export interface UsageSummaryRow {
  ownerUserId: string;

  username: string;
  acquireCount: number;
  acquireFailureCount: number;
  releaseCount: number;
  avgLifetimeMs: number;
  maxLifetimeMs: number;
  totalLifetimeMs: number;
  snapshotCount: number;
  snapshotBytesTotal: number | null;
  latestHour: LatestHourView | null;
}

export interface CategoryView {
  category: string;
  enabled: boolean;
  supportedVersions: string[];
  sdkVersion: string;
}

export interface InstanceView {
  name: string;
  category: string;
  version: string;
  healthy: boolean | null;
  lastProbedAt: string;
  gauges: Record<string, number> | null;
  lastProbeDetail: string | null;
  activeSlots: number | null;
  capacity: number | null;
}

export interface UserView {
  id: string;
  username: string;
  nickName: string;
  role: "ROOT" | "AGENT" | "USER";
  createdAt: string;
}

export interface PageView<T> {
  content: T[];
  page: {
    number: number;
    size: number;
    totalElements: number;
    totalPages: number;
  };
}

export const SLOT_STATUSES: readonly SlotStatus[] = ["PROVISIONED", "ALLOCATED", "FAILED"];
