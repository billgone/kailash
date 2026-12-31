///
/// Copyright (c) 2026 Yiting Qiang
/// SPDX-License-Identifier: MIT
///

import type { KailashClient } from "./client";
import type { AcquireRequest, Slot, SlotCredentials } from "./models";

export class SlotStateError extends Error {
  constructor(
    readonly slotId: string,
    readonly state: "RELEASING" | "RELEASED",
  ) {
    super(`slot ${slotId} is ${state}`);
    this.name = "SlotStateError";
  }
}

function maskAuthUrl(url: string): string {
  const schemeEnd = url.indexOf("://");
  if (schemeEnd < 0) {
    return url;
  }
  const authorityStart = schemeEnd + 3;
  const authorityTail = url.slice(authorityStart);
  const relativeAuthorityEnd = authorityTail.search(/[/?#]/);
  const authorityEnd = relativeAuthorityEnd < 0 ? url.length : authorityStart + relativeAuthorityEnd;
  const authority = url.slice(authorityStart, authorityEnd);
  const at = authority.lastIndexOf("@");
  const maskedAuthority = at >= 0 ? `***@${authority.slice(at + 1)}` : authority;
  return url.slice(0, authorityStart) + maskedAuthority + maskUrlQuery(url.slice(authorityEnd));
}

function maskUrlQuery(pathAndQuery: string): string {
  const fragmentStart = pathAndQuery.indexOf("#");
  const beforeFragment = fragmentStart < 0 ? pathAndQuery : pathAndQuery.slice(0, fragmentStart);
  const fragment = fragmentStart < 0 ? "" : pathAndQuery.slice(fragmentStart);
  const queryStart = beforeFragment.indexOf("?");
  if (queryStart < 0) {
    return pathAndQuery;
  }
  const path = beforeFragment.slice(0, queryStart + 1);
  const query = beforeFragment.slice(queryStart + 1);
  return path + query.split("&").map((pair) =>
    /^(user|password)=/.test(pair) ? `${pair.slice(0, pair.indexOf("=") + 1)}***` : pair,
  ).join("&") + fragment;
}

function maskCredentials(credentials: SlotCredentials | undefined): string {
  if (!credentials) {
    return "null";
  }
  const mask = (value: string | undefined): string => value ? "***" : "null";
  return `username=${mask(credentials.username)}, password=${mask(credentials.password)}, token=${mask(credentials.token)}`;
}

export class KailashSlot {
  private state: "ACTIVE" | "RELEASING" | "RELEASED" = "ACTIVE";

  private constructor(
    private readonly client: KailashClient,
    public readonly slot: Slot,
  ) {}

  static async acquire(client: KailashClient, request: AcquireRequest): Promise<KailashSlot> {
    const slot = await client.slots.acquire({ acquireRequest: request });
    return new KailashSlot(client, slot);
  }

  get slotId(): string {
    return this.slot.slotId;
  }

  get resourceName(): string {
    return this.slot.resourceName;
  }

  get expiresAt(): Date {
    return this.slot.expiresAt;
  }

  async release(): Promise<void> {

    if (this.state !== "ACTIVE") {
      throw new SlotStateError(this.slotId, this.state);
    }
    this.state = "RELEASING";
    try {
      await this.client.slots.release({ slotId: this.slotId });
      this.state = "RELEASED";
    } catch (error) {
      this.state = "ACTIVE";
      throw error;
    }
  }

  toString(): string {
    return this.render();
  }

  [Symbol.for("nodejs.util.inspect.custom")](): string {
    return this.render();
  }

  private render(): string {
    const urls = this.slot.urls;
    const renderedUrls = urls === undefined ? "null" : `{${Object.entries(urls).map(([key, value]) =>
      `${key}=${key.endsWith("Auth") ? maskAuthUrl(value) : value}`,
    ).join(", ")}}`;
    return `KailashSlot(slotId=${this.slotId}, resourceName=${this.resourceName}, expiresAt=${this.expiresAt.toISOString()}, urls=${renderedUrls}, credentials=${maskCredentials(this.slot.credentials)})`;
  }
}
