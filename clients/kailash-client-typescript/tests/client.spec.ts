///
/// Copyright (c) 2026 Yiting Qiang
/// SPDX-License-Identifier: MIT
///

import { describe, expect, it, vi } from "vitest";
import type { FetchAPI, Middleware } from "../src/runtime";
import { Configuration, FetchError, ResponseError } from "../src/runtime";

import { Credentials, KailashClient, KailashClientBuilder } from "../src";
import { KailashApiError } from "../src/errors";

const BASE_URL = "http://k:18080";
const CATEGORIES_URL = `${BASE_URL}/api/categories`;
const LOGIN_URL = `${BASE_URL}/api/auth/login`;

function jsonResponse(status: number, body: unknown): Response {

  const bodyText = status === 204 ? null : JSON.stringify(body);
  return new Response(bodyText, {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

interface RecordedCall {
  url: string;
  headers: Record<string, string>;
  signal: AbortSignal | null | undefined;
  body: BodyInit | null | undefined;
  authScheme: "basic" | "bearer" | undefined;
}

type FetchResult = Response | Error | ((request: { url: string; init: RequestInit }) => Response | Promise<Response>);

function createFetchRecorder() {
  const calls: RecordedCall[] = [];
  const results: FetchResult[] = [];
  const fetchMock = vi.fn(async (input: RequestInfo | URL, init: RequestInit = {}) => {
    const headers = new Headers(init.headers);
    const authorization = headers.get("Authorization") ?? undefined;
    const authScheme = authorization?.startsWith("Basic ")
      ? "basic"
      : authorization?.startsWith("Bearer ")
        ? "bearer"
        : undefined;
    calls.push({
      url: String(input),
      headers: Object.fromEntries(headers.entries()),
      signal: init.signal,
      body: init.body,
      authScheme,
    });

    const result = results.shift();
    if (result === undefined) {
      throw new Error(`unexpected fetch: ${String(input)}`);
    }
    if (result instanceof Error) {
      throw result;
    }
    return typeof result === "function" ? result({ url: String(input), init }) : result;
  });

  return {
    calls,
    fetchMock: fetchMock as unknown as FetchAPI,
    enqueue(result: FetchResult) {
      results.push(result);
    },
  };
}

function loginCalls(calls: RecordedCall[]): RecordedCall[] {
  return calls.filter((call) => call.url === LOGIN_URL);
}

function pendingUntilAbort({ init }: { init: RequestInit }): Promise<Response> {
  return new Promise<Response>((_resolve, reject) => {
    const signal = init.signal;
    if (signal === undefined || signal === null) {
      return;
    }
    const abort = () => reject(signal.reason);
    if (signal.aborted) {
      abort();
      return;
    }
    signal.addEventListener("abort", abort, { once: true });
  });
}

async function settleWithin<T>(
  promise: Promise<T>,
  timeoutMs: number,
): Promise<{ kind: "fulfilled"; value: T } | { kind: "rejected"; reason: unknown } | { kind: "timeout" }> {
  let timer: ReturnType<typeof setTimeout> | undefined;
  try {
    return await Promise.race([
      promise.then(
        (value) => ({ kind: "fulfilled" as const, value }),
        (reason: unknown) => ({ kind: "rejected" as const, reason }),
      ),
      new Promise<{ kind: "timeout" }>((resolve) => {
        timer = setTimeout(() => resolve({ kind: "timeout" }), timeoutMs);
      }),
    ]);
  } finally {
    if (timer !== undefined) {
      clearTimeout(timer);
    }
  }
}

function delayedJsonResponse(body: unknown, delayMs: number): (request: { init: RequestInit }) => Promise<Response> {
  return async ({ init }) => {
    const payload = new TextEncoder().encode(JSON.stringify(body));
    const stream = new ReadableStream<Uint8Array>({
      start(controller) {
        setTimeout(() => {
          if (init.signal?.aborted) {
            controller.error(init.signal.reason);
            return;
          }
          controller.enqueue(payload);
          controller.close();
        }, delayMs);
      },
    });
    return new Response(stream, {
      status: 200,
      headers: { "Content-Type": "application/json" },
    });
  };
}

async function buildTokenClient(fetchApi: FetchAPI): Promise<KailashClient> {
  return KailashClient.builder(BASE_URL, Credentials.token("tok-1"))
    .fetchApi(fetchApi)
    .build();
}

describe("KailashClient builder authentication", () => {
  it("published declarations do not expose either constructor", () => {
    if (false) {
      // @ts-expect-error KailashClient 构造器不是公开入口
      new KailashClient(new Configuration());
      // @ts-expect-error KailashClientBuilder 构造器不是公开入口
      new KailashClientBuilder(BASE_URL, Credentials.none());
    }
  });

  it("builder only stores configuration and does not send a request", () => {
    const recorder = createFetchRecorder();

    const builder = KailashClient.builder(BASE_URL, Credentials.password("u", "p"))
      .fetchApi(recorder.fetchMock);

    expect(builder).toBeInstanceOf(KailashClientBuilder);
    expect(recorder.calls).toHaveLength(0);
  });

  it("password build logs in once, then sends Bearer and never Basic", async () => {
    const recorder = createFetchRecorder();
    const respond = ({ url }: { url: string }) => jsonResponse(
      200,
      url === LOGIN_URL ? { token: "tok-1", expiresAt: "2026-09-09T12:00:00Z" } : [],
    );
    recorder.enqueue(respond);
    recorder.enqueue(respond);

    const client = await KailashClient.builder(BASE_URL, Credentials.password("u", "p"))
      .fetchApi(recorder.fetchMock)
      .build();
    await client.categories.listCategories();

    expect(recorder.calls).toHaveLength(2);
    expect(recorder.calls[0].url).toBe(LOGIN_URL);
    expect(recorder.calls[0].headers["content-type"]).toBe("application/json");
    expect(JSON.parse(String(recorder.calls[0].body))).toEqual({ username: "u", password: "p" });
    expect(recorder.calls[1].url).toBe(CATEGORIES_URL);
    expect(recorder.calls[1].authScheme).toBe("bearer");
    expect(recorder.calls[1].headers.authorization).toBe("Bearer tok-1");
    expect(recorder.calls.some((call) => call.authScheme === "basic")).toBe(false);
    expect(loginCalls(recorder.calls)).toHaveLength(1);
  });

  it("build rejects when the login response is missing a token", async () => {
    const recorder = createFetchRecorder();
    recorder.enqueue(jsonResponse(200, { expiresAt: "2026-09-09T12:00:00Z" }));

    await expect(
      KailashClient.builder(BASE_URL, Credentials.password("u", "p"))
        .fetchApi(recorder.fetchMock)
        .build(),
    ).rejects.toThrow("kailash login response missing token");
    expect(loginCalls(recorder.calls)).toHaveLength(1);
  });

  it("build rejects when the login response carries an empty or blank token", async () => {

    for (const token of ["", "   "]) {
      const recorder = createFetchRecorder();
      recorder.enqueue(jsonResponse(200, { token, expiresAt: "2026-09-09T12:00:00Z" }));

      await expect(
        KailashClient.builder(BASE_URL, Credentials.password("u", "p"))
          .fetchApi(recorder.fetchMock)
          .build(),
      ).rejects.toThrow("kailash login response missing token");
      expect(loginCalls(recorder.calls)).toHaveLength(1);
    }
  });

  it("build preserves the ResponseError type returned by login on 401", async () => {
    const buildRecorder = createFetchRecorder();
    buildRecorder.enqueue(jsonResponse(401, { code: "AUTH-1001", message: "unauthenticated" }));
    const buildError = await KailashClient.builder(BASE_URL, Credentials.password("u", "p"))
      .fetchApi(buildRecorder.fetchMock)
      .build().then(
        () => {
          throw new Error("expected build to reject");
        },
        (error: unknown) => error,
      );

    const loginRecorder = createFetchRecorder();
    const client = await buildTokenClient(loginRecorder.fetchMock);
    loginRecorder.enqueue(jsonResponse(401, { code: "AUTH-1001", message: "unauthenticated" }));
    const loginError = await client.login("u", "p").then(
      () => {
        throw new Error("expected login to reject");
      },
      (error: unknown) => error,
    );

    expect(buildError).toBeInstanceOf(ResponseError);
    expect(loginError).toBeInstanceOf(ResponseError);
    expect((buildError as Error).constructor).toBe((loginError as Error).constructor);
  });

  it("token credentials skip login and send the supplied Bearer token", async () => {
    const recorder = createFetchRecorder();
    recorder.enqueue(jsonResponse(200, []));

    const client = await KailashClient.builder(BASE_URL, Credentials.token("tok-9"))
      .fetchApi(recorder.fetchMock)
      .build();
    await client.categories.listCategories();

    expect(loginCalls(recorder.calls)).toHaveLength(0);
    expect(recorder.calls).toHaveLength(1);
    expect(recorder.calls[0].authScheme).toBe("bearer");
    expect(recorder.calls[0].headers.authorization).toBe("Bearer tok-9");
  });

  it("anonymous credentials skip login and send no Authorization header", async () => {
    const recorder = createFetchRecorder();
    recorder.enqueue(jsonResponse(200, []));

    const client = await KailashClient.builder(BASE_URL, Credentials.none())
      .fetchApi(recorder.fetchMock)
      .build();
    await client.categories.listCategories();

    expect(loginCalls(recorder.calls)).toHaveLength(0);
    expect(recorder.calls).toHaveLength(1);
    expect(recorder.calls[0].authScheme).toBeUndefined();
    expect(recorder.calls[0].headers.authorization).toBeUndefined();
  });

  it("builder rejects missing credentials without sending a request", () => {
    const recorder = createFetchRecorder();

    expect(() => KailashClient.builder(BASE_URL)).toThrowError("kailash client: credentials is required");
    expect(recorder.calls).toHaveLength(0);
  });

  it("timeout adds an AbortSignal to login and business requests", async () => {
    const recorder = createFetchRecorder();
    recorder.enqueue(jsonResponse(200, { token: "tok-1" }));
    recorder.enqueue(jsonResponse(200, []));

    const client = await KailashClient.builder(BASE_URL, Credentials.password("u", "p"))
      .timeout(20)
      .fetchApi(recorder.fetchMock)
      .build();
    await client.categories.listCategories();

    expect(recorder.calls).toHaveLength(2);
    for (const call of recorder.calls) {
      expect(call.signal).toBeInstanceOf(AbortSignal);
    }
  });

  it("without timeout the request signal stays undefined", async () => {
    const recorder = createFetchRecorder();
    recorder.enqueue(jsonResponse(200, []));

    const client = await buildTokenClient(recorder.fetchMock);
    await client.categories.listCategories();

    expect(recorder.calls[0].signal).toBeUndefined();
  });

  it("timeout does not replace a caller-provided signal", async () => {
    const recorder = createFetchRecorder();
    recorder.enqueue(jsonResponse(200, []));
    const client = await KailashClient.builder(BASE_URL, Credentials.token("tok-1"))
      .timeout(20)
      .fetchApi(recorder.fetchMock)
      .build();
    const controller = new AbortController();

    await client.categories.listCategories({ signal: controller.signal });

    expect(recorder.calls[0].signal).toBe(controller.signal);
  });

  it("timeout aborts a pending business request within one second", async () => {
    const recorder = createFetchRecorder();
    recorder.enqueue(pendingUntilAbort);
    const client = await KailashClient.builder(BASE_URL, Credentials.token("tok-1"))
      .timeout(20)
      .fetchApi(recorder.fetchMock)
      .build();

    const outcome = await settleWithin(client.categories.listCategories(), 1_000);

    expect(outcome.kind).toBe("rejected");
    if (outcome.kind !== "rejected") {
      throw new Error("expected the request to reject");
    }
    expect(outcome.reason).toBeInstanceOf(FetchError);
    expect(outcome.reason).toMatchObject({ cause: { name: "AbortError" } });
  });

  it("timeout stops timing after response headers so the body stream can finish later", async () => {
    const recorder = createFetchRecorder();
    recorder.enqueue(delayedJsonResponse([], 40));
    const client = await KailashClient.builder(BASE_URL, Credentials.token("tok-1"))
      .timeout(20)
      .fetchApi(recorder.fetchMock)
      .build();

    await expect(client.categories.listCategories()).resolves.toEqual([]);
  });

  it("logout clears authentication without re-login, and explicit login installs a new Bearer token", async () => {
    const recorder = createFetchRecorder();
    recorder.enqueue(jsonResponse(200, { token: "tok-1" }));
    recorder.enqueue(jsonResponse(204, null));
    recorder.enqueue(jsonResponse(200, []));
    recorder.enqueue(jsonResponse(200, { token: "tok-2" }));
    recorder.enqueue(jsonResponse(200, []));
    const client = await KailashClient.builder(BASE_URL, Credentials.password("u", "p"))
      .fetchApi(recorder.fetchMock)
      .build();

    await client.logout();
    await client.categories.listCategories();

    expect(recorder.calls[2].authScheme).toBeUndefined();
    expect(recorder.calls[2].headers.authorization).toBeUndefined();
    expect(loginCalls(recorder.calls)).toHaveLength(1);

    await client.login("u", "p");
    await client.categories.listCategories();

    expect(recorder.calls[4].authScheme).toBe("bearer");
    expect(recorder.calls[4].headers.authorization).toBe("Bearer tok-2");
    expect(loginCalls(recorder.calls)).toHaveLength(2);
  });

  it("a business 401 is surfaced without re-login or replay", async () => {
    const recorder = createFetchRecorder();
    recorder.enqueue(jsonResponse(200, { token: "tok-1" }));
    recorder.enqueue(jsonResponse(401, { code: "AUTH-1003", message: "token expired" }));
    const client = await KailashClient.builder(BASE_URL, Credentials.password("u", "p"))
      .fetchApi(recorder.fetchMock)
      .build();

    const error = await client.categories.listCategories().then(
      () => {
        throw new Error("expected the business request to reject");
      },
      (reason: unknown) => reason,
    );

    expect(error).toBeInstanceOf(ResponseError);
    expect(recorder.calls).toHaveLength(2);
    expect(loginCalls(recorder.calls)).toHaveLength(1);
    expect(recorder.calls[1].authScheme).toBe("bearer");
  });

  it("preserves custom headers supplied as a Headers instance", async () => {
    const recorder = createFetchRecorder();
    recorder.enqueue(jsonResponse(200, []));
    const client = await buildTokenClient(recorder.fetchMock);

    await client.categories.listCategories({
      headers: new Headers({ "X-Custom": "kept" }),
    });

    expect(recorder.calls[0].headers["x-custom"]).toBe("kept");
    expect(recorder.calls[0].headers.authorization).toBe("Bearer tok-1");
  });

  it("preserves custom headers supplied as a tuple array", async () => {
    const recorder = createFetchRecorder();
    recorder.enqueue(jsonResponse(200, []));
    const client = await buildTokenClient(recorder.fetchMock);

    await client.categories.listCategories({
      headers: [["X-Custom", "kept"], ["X-Second", "also-kept"]],
    });

    expect(recorder.calls[0].headers["x-custom"]).toBe("kept");
    expect(recorder.calls[0].headers["x-second"]).toBe("also-kept");
    expect(recorder.calls[0].headers.authorization).toBe("Bearer tok-1");
  });

  it("custom fetch handles login and business requests while middleware marks only business requests", async () => {
    const recorder = createFetchRecorder();
    const middlewareRequests: string[] = [];
    const middleware: Middleware = {
      pre: async ({ url, init }) => {
        middlewareRequests.push(url);
        const headers = new Headers(init.headers);
        headers.set("X-Middleware", "marker");
        return { url, init: { ...init, headers } };
      },
    };
    recorder.enqueue(jsonResponse(200, { token: "tok-1" }));
    recorder.enqueue(jsonResponse(200, []));

    const client = await KailashClient.builder(BASE_URL, Credentials.password("u", "p"))
      .fetchApi(recorder.fetchMock)
      .middleware(middleware)
      .build();
    await client.categories.listCategories();

    expect(recorder.fetchMock).toHaveBeenCalledTimes(2);
    expect(middlewareRequests).toEqual([CATEGORIES_URL]);
    expect(recorder.calls[0].headers["x-middleware"]).toBeUndefined();
    expect(recorder.calls[1].headers["x-middleware"]).toBe("marker");
  });
});

describe("KailashApiError unified error presentation", () => {
  async function catchApiError(status: number, body: unknown, contentType = "application/json"): Promise<KailashApiError> {
    const recorder = createFetchRecorder();
    const bodyText = typeof body === "string" ? body : JSON.stringify(body);
    recorder.enqueue(new Response(bodyText, { status, headers: { "Content-Type": contentType } }));
    const client = await buildTokenClient(recorder.fetchMock);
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

    expect(err).toBeInstanceOf(KailashApiError);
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
    const recorder = createFetchRecorder();
    recorder.enqueue(new TypeError("fetch failed"));
    const client = await buildTokenClient(recorder.fetchMock);

    const err = await KailashApiError.fromUnknown(await client.categories.listCategories().then(
      () => { throw new Error("expected reject"); },
      (e: unknown) => e,
    ));

    expect(err.status).toBe(0);
    expect(err.messageKey).toBeUndefined();
    expect(err.message).toContain("fetch failed");
  });
});
