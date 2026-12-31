/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: MIT
 */

export class KailashSlot {
  #client;
  #state = "ACTIVE";

  constructor(client, slot) {
    this.#client = client;
    this.slot = slot;
  }

  slot;

  get slotId() {
    return this.slot.slotId;
  }

  get resourceName() {
    return this.slot.resourceName;
  }

  get expiresAt() {
    return this.slot.expiresAt;
  }

  static async acquire(client, request) {
    const slot = await new Promise((resolve, reject) => {
      client.slots.acquire(request, (error, data) => (error ? reject(error) : resolve(data)));
    });
    return new KailashSlot(client, slot);
  }

  async release() {

    if (this.#state !== "ACTIVE") {
      throw new SlotStateError(this.slotId, this.#state);
    }
    this.#state = "RELEASING";
    try {
      await new Promise((resolve, reject) => {
        this.#client.slots.release(this.slotId, (error) => (error ? reject(error) : resolve(undefined)));
      });
      this.#state = "RELEASED";
    } catch (error) {
      this.#state = "ACTIVE";
      throw error;
    }
  }

  toString() {
    return `KailashSlot(slotId=${this.slotId}, resourceName=${this.resourceName}, expiresAt=${this.expiresAt.toISOString()}, urls=${renderUrls(this.slot.urls)}, credentials=${renderCredentials(this.slot.credentials)})`;
  }

  [Symbol.for("nodejs.util.inspect.custom")]() {
    return this.toString();
  }
}

export class SlotStateError extends Error {

  constructor(slotId, state) {
    super(state === "RELEASING" ? `kailash slot ${slotId} is being released` : `kailash slot ${slotId} is already released`);
    this.name = "SlotStateError";
    this.slotId = slotId;
    this.state = state;
  }
}

function maskAuthUrl(url) {
  if (url === null || url === undefined || url.length === 0) {
    return url;
  }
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
  return url.slice(0, authorityStart) + maskedAuthority + maskQuery(url.slice(authorityEnd));
}

function maskQuery(pathAndQuery) {
  const fragmentStart = pathAndQuery.indexOf("#");
  const beforeFragment = fragmentStart < 0 ? pathAndQuery : pathAndQuery.slice(0, fragmentStart);
  const fragment = fragmentStart < 0 ? "" : pathAndQuery.slice(fragmentStart);
  const queryStart = beforeFragment.indexOf("?");
  if (queryStart < 0) {
    return pathAndQuery;
  }
  const path = beforeFragment.slice(0, queryStart);
  const pairs = beforeFragment.slice(queryStart + 1).split("&");
  const maskedPairs = pairs.map((pair) => {
    if (pair.startsWith("user=") || pair.startsWith("password=")) {
      return `${pair.slice(0, pair.indexOf("="))}=***`;
    }
    return pair;
  });
  return `${path}?${maskedPairs.join("&")}${fragment}`;
}

function renderUrls(urls) {
  if (urls === null || urls === undefined) {
    return "null";
  }
  const entries = Object.entries(urls).map(([key, value]) => {
    const renderedValue = key.endsWith("Auth") && value !== null && value !== undefined ? maskAuthUrl(value) : value;
    return `${key}=${renderedValue}`;
  });
  return `{${entries.join(", ")}}`;
}

function renderCredentials(credentials) {
  if (credentials === null || credentials === undefined) {
    return "null";
  }
  const values = ["username", "password", "token"].map((key) => {
    const value = credentials[key];
    return `${key}=${value ? "***" : "null"}`;
  });
  return `{${values.join(", ")}}`;
}
