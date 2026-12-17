///
/// Copyright (c) 2026 Yiting Qiang
/// SPDX-License-Identifier: MIT
///

import { beforeEach, describe, expect, it, vi } from "vitest";
import type { FetchAPI } from "../src/runtime";

import { KailashClient } from "../src/client";
import { KailashApiError } from "../src/errors";

function jsonResponse(status: number, body: unknown): Response {

  const bodyText = status === 204 ? null : JSON.stringify(body);
  return new Response(bodyText, {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

describe("KailashClient wrapper", () => {
  let fetchMock: ReturnType<typeof vi.fn>;

  beforeEach(() => {
    fetchMock = vi.fn();
  });

  it("constructor Basic: the Authorization header is Basic base64(user:pass)", async () => {
    fetchMock.mockResolvedValueOnce(jsonResponse(200, []));
    const client = new KailashClient("http://k:18080", ["u", "p"], fetchMock as unknown as FetchAPI);

    await client.categories.listCategories();

    const headers = fetchMock.mock.calls[0][1].headers as Record<string, string>;
    expect(headers.Authorization).toBe(`Basic ${btoa("u:p")}`);
    expect(String(fetchMock.mock.calls[0][0])).toBe("http://k:18080/api/categories");
  });

  it("after login, Bearer takes precedence over Basic", async () => {
    fetchMock.mockResolvedValueOnce(jsonResponse(200, { token: "tok-1", expiresAt: "2026-09-09T12:00:00Z" }));
    const client = new KailashClient("http://k:18080", ["u", "p"], fetchMock as unknown as FetchAPI);

    await client.login("u", "p");
    expect(fetchMock.mock.calls[0][0]).toBe("http://k:18080/api/auth/login");

    fetchMock.mockResolvedValueOnce(jsonResponse(200, []));
    await client.categories.listCategories();
    const headers = fetchMock.mock.calls[1][1].headers as Record<string, string>;
    expect(headers.Authorization).toBe("Bearer tok-1");
  });

  it("no auth arguments means no Authorization header", async () => {
    fetchMock.mockResolvedValueOnce(jsonResponse(200, []));
    const client = new KailashClient("http://k:18080", undefined, fetchMock as unknown as FetchAPI);

    await client.categories.listCategories();

    const headers = fetchMock.mock.calls[0][1].headers as Record<string, string>;
    expect(headers.Authorization).toBeUndefined();
  });

  it("login response missing token throws (fail-fast, never a null token)", async () => {
    fetchMock.mockResolvedValueOnce(jsonResponse(200, { expiresAt: "2026-09-09T12:00:00Z" }));
    const client = new KailashClient("http://k:18080", ["u", "p"], fetchMock as unknown as FetchAPI);

    await expect(client.login("u", "p")).rejects.toThrow("kailash login response missing token");

    fetchMock.mockResolvedValueOnce(jsonResponse(200, []));
    await client.categories.listCategories();
    const headers = fetchMock.mock.calls[1][1].headers as Record<string, string>;
    expect(headers.Authorization).toBe(`Basic ${btoa("u:p")}`);
  });

  it("logout calls the endpoint and clears the token (falls back to Basic)", async () => {
    fetchMock.mockResolvedValueOnce(jsonResponse(200, { token: "tok-1", expiresAt: "2026-09-09T12:00:00Z" }));
    const client = new KailashClient("http://k:18080", ["u", "p"], fetchMock as unknown as FetchAPI);
    await client.login("u", "p");

    fetchMock.mockResolvedValueOnce(jsonResponse(204, null));
    await client.logout();

    fetchMock.mockResolvedValueOnce(jsonResponse(200, []));
    await client.categories.listCategories();
    const headers = fetchMock.mock.calls[2][1].headers as Record<string, string>;
    expect(headers.Authorization).toBe(`Basic ${btoa("u:p")}`);
  });
});

describe("KailashApiError unified error presentation", () => {
  let fetchMock: ReturnType<typeof vi.fn>;

  beforeEach(() => {
    fetchMock = vi.fn();
  });

  async function catchApiError(status: number, body: unknown, contentType = "application/json"): Promise<KailashApiError> {
    const bodyText = typeof body === "string" ? body : JSON.stringify(body);
    fetchMock.mockResolvedValueOnce(new Response(bodyText, { status, headers: { "Content-Type": contentType } }));
    const client = new KailashClient("http://k:18080", ["u", "p"], fetchMock as unknown as FetchAPI);
    try {
      await client.categories.listCategories();
      throw new Error("expected api call to reject");
    } catch (e) {
      return KailashApiError.fromUnknown(e);
    }
  }

  it("401 + ErrorResponse body: extracts messageKey/message", async () => {
    const err = await catchApiError(401, { code: "AUTH-1001", message: "unauthenticated", messageKey: "kailash.auth.unauthenticated" });

    expect(err).toBeInstanceOf(KailashApiError);
    expect(err.status).toBe(401);
    expect(err.messageKey).toBe("kailash.auth.unauthenticated");
    expect(err.message).toBe("unauthenticated");
  });

  it("403 + ErrorResponse body: extracts messageKey/message", async () => {
    const err = await catchApiError(403, { code: "AUTH-1002", message: "forbidden", messageKey: "kailash.auth.forbidden" });

    expect(err.status).toBe(403);
    expect(err.messageKey).toBe("kailash.auth.forbidden");
    expect(err.message).toBe("forbidden");
  });

  it("JSON body without messageKey/message falls back to statusText/HTTP status line without throwing", async () => {
    const err = await catchApiError(403, { error: "nope" });

    expect(err.status).toBe(403);
    expect(err.messageKey).toBeUndefined();

    expect(err.message).toMatch(/^(Forbidden|HTTP 403)$/);
  });

  it("message without messageKey keeps the message and leaves messageKey undefined", async () => {
    const err = await catchApiError(400, { message: "invalid argument" });

    expect(err.status).toBe(400);
    expect(err.messageKey).toBeUndefined();
    expect(err.message).toBe("invalid argument");
  });

  it("non-JSON body (plain text) falls back without throwing", async () => {
    const err = await catchApiError(502, "<html>bad gateway</html>", "text/html");

    expect(err.status).toBe(502);
    expect(err.messageKey).toBeUndefined();
    expect(err.message).toMatch(/^(Bad Gateway|HTTP 502)$/);
  });

  it("network failure (fetch reject) yields status 0 + the original message", async () => {
    fetchMock.mockRejectedValueOnce(new TypeError("fetch failed"));
    const client = new KailashClient("http://k:18080", ["u", "p"], fetchMock as unknown as FetchAPI);

    const err = await KailashApiError.fromUnknown(await client.categories.listCategories().then(
      () => { throw new Error("expected reject"); },
      (e: unknown) => e,
    ));

    expect(err.status).toBe(0);
    expect(err.messageKey).toBeUndefined();
    expect(err.message).toContain("fetch failed");
  });
});
