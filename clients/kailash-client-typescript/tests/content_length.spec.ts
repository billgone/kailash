///
/// Copyright (c) 2026 Yiting Qiang
/// SPDX-License-Identifier: MIT
///

import { afterAll, beforeAll, describe, expect, it } from "vitest";
import { createServer, type IncomingMessage, type Server } from "node:http";
import type { AddressInfo } from "node:net";
import type { FetchAPI } from "../src/runtime";

import { Credentials, KailashClient } from "../src";

describe("login request carries Content-Length (real server, real fetch)", () => {
  let server: Server;
  let baseUrl: string;
  let gotContentLength: string | undefined;
  let gotTransferEncoding: string | undefined;
  let gotBodyBytes: number;

  beforeAll(async () => {
    server = createServer((req: IncomingMessage, res) => {
      const chunks: Buffer[] = [];
      req.on("data", (chunk: Buffer) => chunks.push(chunk));
      req.on("end", () => {
        gotBodyBytes = Buffer.concat(chunks).length;
        gotContentLength = req.headers["content-length"];
        gotTransferEncoding = req.headers["transfer-encoding"];
        res.writeHead(200, { "Content-Type": "application/json" });
        res.end(JSON.stringify({ token: "tok-1", expiresAt: "2026-09-09T12:00:00Z" }));
      });
    });
    await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", () => resolve()));
    baseUrl = `http://127.0.0.1:${(server.address() as AddressInfo).port}`;
  });

  afterAll(async () => {
    await new Promise<void>((resolve) => server.close(() => resolve()));
  });

  it("sends Content-Length equal to the body byte count and no Transfer-Encoding", async () => {

    const client = await KailashClient.builder(baseUrl, Credentials.password("u", "p"))
      .fetchApi(fetch as unknown as FetchAPI)
      .build();

    expect(gotTransferEncoding).toBeUndefined();
    expect(gotContentLength).toBe(String(gotBodyBytes));
  });
});
