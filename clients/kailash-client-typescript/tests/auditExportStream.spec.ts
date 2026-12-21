///
/// Copyright (c) 2026 Yiting Qiang
/// SPDX-License-Identifier: MIT
///

import { beforeEach, describe, expect, it, vi } from "vitest";
import type { FetchAPI } from "../src/runtime";

import { Credentials, KailashClient } from "../src";

function ndjsonResponse(lines: string[]): Response {
  return new Response(lines.join("\n") + "\n", {
    status: 200,
    headers: { "Content-Type": "application/x-ndjson" },
  });
}

async function readAll(stream: ReadableStream<Uint8Array>): Promise<string> {
  const reader = stream.getReader();
  const decoder = new TextDecoder();
  let text = "";
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    text += decoder.decode(value, { stream: true });
  }
  return text + decoder.decode();
}

describe("audit export streaming contract (format: byte -> ReadableStream)", () => {
  let fetchMock: ReturnType<typeof vi.fn>;

  beforeEach(() => {
    fetchMock = vi.fn();
  });

  it("auditEventsExport returns a ReadableStream<Uint8Array>; NDJSON parses line by line when read in chunks", async () => {
    fetchMock.mockResolvedValueOnce(
      ndjsonResponse(['{"eventId":"e1"}', '{"eventId":"e2"}', '{"eventId":"e3"}']),
    );
    const client = await KailashClient.builder("http://k:18080", Credentials.token("tok-1"))
      .fetchApi(fetchMock as unknown as FetchAPI)
      .build();

    const stream = await client.audit.auditEventsExport({ eventType: "ACQUIRE" });

    expect(stream).toBeInstanceOf(ReadableStream);
    const text = await readAll(stream);
    const events = text.split("\n").filter((line) => line !== "").map((line) => JSON.parse(line));
    expect(events.map((e) => e.eventId)).toEqual(["e1", "e2", "e3"]);

    expect(String(fetchMock.mock.calls[0][0])).toBe("http://k:18080/api/audit/events/export?eventType=ACQUIRE");
  });

  it("Raw form keeps the fetch Response -- the web download consumer (response.raw.blob()) is unaffected", async () => {
    fetchMock.mockResolvedValueOnce(ndjsonResponse(['{"eventId":"e1"}']));
    const client = await KailashClient.builder("http://k:18080", Credentials.token("tok-1"))
      .fetchApi(fetchMock as unknown as FetchAPI)
      .build();

    const response = await client.audit.auditEventsExportRaw({});

    expect(response.raw).toBeInstanceOf(Response);
    const blob = await response.raw.blob();
    expect(await blob.text()).toBe('{"eventId":"e1"}\n');
  });

  it("403 non-ROOT: non-2xx fetch throws ApiError as usual (the stream channel does not swallow errors)", async () => {
    fetchMock.mockResolvedValueOnce(
      new Response(JSON.stringify({ code: "AUTH-1004", message: "audit endpoints require ROOT" }), {
        status: 403,
        headers: { "Content-Type": "application/json" },
      }),
    );
    const client = await KailashClient.builder("http://k:18080", Credentials.token("tok-1"))
      .fetchApi(fetchMock as unknown as FetchAPI)
      .build();

    await expect(client.audit.auditEventsExport({})).rejects.toThrow();
  });
});
