///
/// Copyright (c) 2026 Yiting Qiang
/// SPDX-License-Identifier: BUSL-1.1
///

export interface TtlResult {
  text: string;

  low: boolean;
}

const MINUTE = 60;
const HOUR = 3600;
const DAY = 86400;

function toMs(input: string | Date): number {
  return input instanceof Date ? input.getTime() : new Date(input).getTime();
}

export function formatTtl(expiresAt: string | Date, now: number | Date = Date.now()): TtlResult {
  const nowMs = typeof now === "number" ? now : now.getTime();
  const remainSec = Math.max(0, Math.round((toMs(expiresAt) - nowMs) / 1000));
  const low = remainSec < 10 * MINUTE;
  if (remainSec >= HOUR) {
    const h = Math.floor(remainSec / HOUR);
    const m = Math.floor((remainSec % HOUR) / MINUTE);
    return { text: `${h}h ${m}m`, low };
  }
  const m = Math.floor(remainSec / MINUTE);
  const s = remainSec % MINUTE;
  return { text: `${m}m ${s}s`, low };
}

export function formatElapsed(createdAt: string | Date, now: number | Date = Date.now()): string {
  const nowMs = typeof now === "number" ? now : now.getTime();
  const elapsedSec = Math.max(0, Math.round((nowMs - toMs(createdAt)) / 1000));
  if (elapsedSec >= DAY) return `${Math.floor(elapsedSec / DAY)}d`;
  if (elapsedSec >= HOUR) return `${Math.floor(elapsedSec / HOUR)}h`;
  if (elapsedSec >= MINUTE) return `${Math.floor(elapsedSec / MINUTE)}m`;
  return `${elapsedSec}s`;
}
