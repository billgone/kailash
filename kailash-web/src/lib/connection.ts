///
/// Copyright (c) 2026 Yiting Qiang
/// SPDX-License-Identifier: BUSL-1.1
///

import type { SlotView } from "./types";

const AUTH_KEY_SUFFIX = /Auth$/;

export function secretFreeUrl(slot: Pick<SlotView, "connection" | "urls">): string {
  for (const [key, url] of Object.entries(slot.urls)) {
    if (!AUTH_KEY_SUFFIX.test(key) && url !== "") {
      return url;
    }
  }
  const host = slot.connection?.host;
  if (host === null || host === undefined || host === "") {
    return "—";
  }
  const port = slot.connection?.port;
  return port === null || port === undefined ? host : `${host}:${port}`;
}
