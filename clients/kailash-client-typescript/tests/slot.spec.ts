///
/// Copyright (c) 2026 Yiting Qiang
/// SPDX-License-Identifier: MIT
///

import { inspect } from "node:util";
import { describe, expect, it, vi } from "vitest";
import type { FetchAPI } from "../src/runtime";
import { ResponseError } from "../src/runtime";
import {
  AcquireRequestWhenFullEnum,
  Credentials,
  KailashApiError,
  KailashClient,
  KailashSlot,
  SlotStateError,
} from "../src";
import type { AcquireRequest } from "../src";

const BASE_URL = "http://k:18080";

function acquireResponse(overrides: Record<string, unknown> = {}): Record<string, unknown> {
  return {
    slotId: "slot-1",
    resourceName: "kg_abc_demo",
    expiresAt: "2026-12-31T00:00:00Z",
    urls: {
      http: "http://pg:5432/k",
      libpqAuth: "postgresql://role:SECRET@pg:5432/k?options=-c%20search_path%3Dkg",
    },
    credentials: { username: "role", password: "SECRET" },
    ...overrides,
  };
}

function jsonResponse(status: number, body: unknown): Response {
  return new Response(status === 204 ? null : JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

interface RecordedCall {
  method: string;
  path: string;
  body: unknown;
}

function createClient(body: Record<string, unknown>, deleteResponse: () => Response | Promise<Response>) {
  const calls: RecordedCall[] = [];
  const fetchMock = vi.fn(async (input: RequestInfo | URL, init: RequestInit = {}) => {
    const url = new URL(String(input));
    calls.push({
      method: init.method ?? "GET",
      path: url.pathname,
      body: init.body === undefined ? undefined : JSON.parse(String(init.body)),
    });
    if (init.method === "POST" && url.pathname === "/api/slots") {
      return jsonResponse(200, body);
    }
    if (init.method === "DELETE" && url.pathname === "/api/slots/slot-1") {
      return deleteResponse();
    }
    throw new Error(`unexpected fetch: ${init.method ?? "GET"} ${url.pathname}`);
  });
  return {
    calls,
    fetchMock: fetchMock as unknown as FetchAPI,
  };
}

const request: AcquireRequest = {
  spec: { category: "postgresql" },
  whenFull: AcquireRequestWhenFullEnum.FailFast,
  clientId: "client-1",
  idempotencyKey: "idem-1",
};

async function buildClient(
  body: Record<string, unknown>,
  deleteResponse: () => Response | Promise<Response> = () => jsonResponse(204, null),
) {
  const recorder = createClient(body, deleteResponse);
  const client = await KailashClient.builder(BASE_URL, Credentials.token("t"))
    .fetchApi(recorder.fetchMock)
    .build();
  return { client, ...recorder };
}

describe("KailashSlot", () => {
  it("acquire sends the request and exposes non-null identity fields", async () => {
    const { client, calls, fetchMock } = await buildClient(acquireResponse());

    const handle = await KailashSlot.acquire(client, request);

    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(calls).toEqual([{ method: "POST", path: "/api/slots", body: request }]);
    expect(handle.slotId).toBe("slot-1");
    expect(handle.resourceName).toBe("kg_abc_demo");
    expect(handle.expiresAt).toEqual(new Date("2026-12-31T00:00:00Z"));
    expect(handle.slot).toMatchObject({
      slotId: "slot-1",
      resourceName: "kg_abc_demo",
      expiresAt: new Date("2026-12-31T00:00:00Z"),
      urls: acquireResponse().urls,
      credentials: acquireResponse().credentials,
    });
  });

  it("acquire propagates the client error and returns nothing", async () => {
    const recorder = createClient(acquireResponse(), () => jsonResponse(204, null));
    recorder.fetchMock = vi.fn(async () => jsonResponse(503, { message: "unavailable" })) as unknown as FetchAPI;
    const client = await KailashClient.builder(BASE_URL, Credentials.token("t"))
      .fetchApi(recorder.fetchMock)
      .build();

    const acquireSpy = vi.spyOn(client.slots, "acquire");
    const error = await KailashSlot.acquire(client, request).then(
      () => undefined,
      (reason: unknown) => reason,
    );

    expect(error).toBeInstanceOf(ResponseError);
    expect(error).not.toBeInstanceOf(KailashApiError);
    expect(error).toMatchObject({ response: { status: 503 } });
    await expect(acquireSpy.mock.results[0].value).rejects.toBe(error);
  });

  it("release succeeds then a second call rejects with RELEASED", async () => {
    const { client, calls } = await buildClient(acquireResponse());
    const handle = await KailashSlot.acquire(client, request);

    await handle.release();

    expect(calls[1]).toEqual({ method: "DELETE", path: "/api/slots/slot-1", body: undefined });
    await expect(handle.release()).rejects.toMatchObject({
      constructor: SlotStateError,
      slotId: "slot-1",
      state: "RELEASED",
    });
    expect(calls).toHaveLength(2);
  });

  it("release failure resets to ACTIVE so the caller can retry", async () => {
    let attempt = 0;
    const { client, calls } = await buildClient(acquireResponse(), () =>
      ++attempt === 1 ? jsonResponse(500, { message: "failed" }) : jsonResponse(204, null),
    );
    const handle = await KailashSlot.acquire(client, request);
    const releaseSpy = vi.spyOn(client.slots, "release");

    const firstError = await handle.release().then(
      () => undefined,
      (reason: unknown) => reason,
    );
    expect(firstError).toBeInstanceOf(ResponseError);
    await expect(releaseSpy.mock.results[0].value).rejects.toBe(firstError);
    await expect(handle.release()).resolves.toBeUndefined();

    expect(calls.filter((call) => call.method === "DELETE")).toHaveLength(2);
  });

  it("a second release while the first is in flight rejects with RELEASING", async () => {
    let finishDelete!: (response: Response) => void;
    const pendingDelete = new Promise<Response>((resolve) => { finishDelete = resolve; });
    const { client, calls } = await buildClient(acquireResponse(), () => pendingDelete);
    const handle = await KailashSlot.acquire(client, request);

    const first = handle.release();
    const second = handle.release();
    await expect(second).rejects.toMatchObject({
      constructor: SlotStateError,
      slotId: "slot-1",
      state: "RELEASING",
    });
    expect(calls.filter((call) => call.method === "DELETE")).toHaveLength(1);

    finishDelete(jsonResponse(204, null));
    await expect(first).resolves.toBeUndefined();
    expect(calls.filter((call) => call.method === "DELETE")).toHaveLength(1);
  });

  it("toString and console output never contain credentials", async () => {
    const { client } = await buildClient(acquireResponse());
    const handle = await KailashSlot.acquire(client, request);

    for (const output of [handle.toString(), inspect(handle)]) {
      expect(output).toContain("***@pg:5432");
      expect(output).toContain("http://pg:5432/k");
      expect(output).toContain("username=***, password=***, token=null");
      expect(output).not.toContain("role:SECRET");
      expect(output).not.toContain("SECRET");
    }
    expect(handle[Symbol.for("nodejs.util.inspect.custom")]()).toBe(handle.toString());
    expect(handle.slot.credentials).toEqual({ username: "role", password: "SECRET" });
    expect(handle.slot.urls?.libpqAuth).toContain("role:SECRET");
  });

  it("toString masks user and password query parameters on Auth keys", async () => {
    const { client } = await buildClient(acquireResponse({
      urls: {
        http: "http://pg:5432/k?user=a&password=b",
        jdbcAuth: "postgresql://pg:5432/k?user=a&password=b&sslmode=require",
      },
    }));
    const handle = await KailashSlot.acquire(client, request);

    const output = handle.toString();
    expect(output).toContain("jdbcAuth=postgresql://pg:5432/k?user=***&password=***&sslmode=require");
    expect(output).toContain("http://pg:5432/k?user=a&password=b");
    expect(output).not.toContain("postgresql://pg:5432/k?user=a");
    expect(output).not.toContain("password=b&sslmode=require");
  });

  it("toString masks query credentials when an Auth URL has no path", async () => {
    const { client } = await buildClient(acquireResponse({
      urls: {
        jdbcAuth: "postgresql://role:SECRET@pg:5432?user=a&password=b",
      },
    }));
    const handle = await KailashSlot.acquire(client, request);

    const output = handle.toString();
    expect(output).toContain("jdbcAuth=postgresql://***@pg:5432?user=***&password=***");
    expect(output).not.toContain("role:SECRET");
    expect(output).not.toContain("user=a");
    expect(output).not.toContain("password=b");
    expect(handle.slot.urls?.jdbcAuth).toBe("postgresql://role:SECRET@pg:5432?user=a&password=b");
  });

  it("toString masks query credentials before a fragment and preserves the fragment", async () => {
    const { client } = await buildClient(acquireResponse({
      urls: {
        jdbcAuth: "postgresql://role:SECRET@pg:5432/k?user=a&password=b#fragment",
      },
    }));
    const handle = await KailashSlot.acquire(client, request);

    const output = handle.toString();
    expect(output).toContain("jdbcAuth=postgresql://***@pg:5432/k?user=***&password=***#fragment");
    expect(output).not.toContain("role:SECRET");
    expect(output).not.toContain("user=a");
    expect(output).not.toContain("password=b");
  });

  it("toString leaves query-like text inside a fragment unchanged", async () => {
    const { client } = await buildClient(acquireResponse({
      urls: {
        jdbcAuth: "postgresql://role:SECRET@pg:5432/k#fragment?user=a&password=b",
      },
    }));
    const handle = await KailashSlot.acquire(client, request);

    const output = handle.toString();
    expect(output).toContain("jdbcAuth=postgresql://***@pg:5432/k#fragment?user=a&password=b");
    expect(output).not.toContain("role:SECRET");
  });

  it("toString prints null for absent credential fields", async () => {
    const { client } = await buildClient(acquireResponse({
      credentials: { token: "TOPSECRET" },
    }));
    const handle = await KailashSlot.acquire(client, request);

    const output = handle.toString();
    expect(output).toContain("username=null, password=null, token=***");
    expect(output).not.toContain("TOPSECRET");
  });

  it("toString and inspect print null when urls and credentials are both absent", async () => {
    const { client } = await buildClient(acquireResponse({
      urls: undefined,
      credentials: undefined,
    }));
    const handle = await KailashSlot.acquire(client, request);

    for (const output of [handle.toString(), inspect(handle)]) {
      expect(output).toContain("urls=null, credentials=null");
    }
  });
});
