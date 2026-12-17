#!/usr/bin/env python3
#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

from __future__ import annotations

import asyncio
import json
import logging
import os
from dataclasses import dataclass
from typing import Any

@dataclass
class ProxyState:

    response_delay_seconds: float = 0.0
    draining: bool = False
    cut: bool = False

class TopologyProxy:

    def __init__(self, target_host: str, target_port: int) -> None:
        self.target_host = target_host
        self.target_port = target_port
        self.state = ProxyState()
        self.active_writers: set[asyncio.StreamWriter] = set()

    async def handle_forward(
        self, client_reader: asyncio.StreamReader, client_writer: asyncio.StreamWriter
    ) -> None:

        if self.state.cut or self.state.draining:
            logging.info("connection rejected")
            client_writer.close()
            await client_writer.wait_closed()
            return

        self.active_writers.add(client_writer)
        upstream_writer: asyncio.StreamWriter | None = None
        try:
            try:
                upstream_reader, opened_writer = await asyncio.wait_for(
                    asyncio.open_connection(self.target_host, self.target_port), timeout=5
                )
                upstream_writer = opened_writer
            except (OSError, TimeoutError):
                logging.info("upstream connect failed")
                return
            if self.state.cut or self.state.draining:
                logging.info("connection rejected")
                return
            self.active_writers.add(opened_writer)
            logging.info("connection opened")
            async with asyncio.TaskGroup() as tasks:
                tasks.create_task(self._pump_requests(client_reader, opened_writer))
                tasks.create_task(self._pump_responses(upstream_reader, client_writer))
        finally:
            if upstream_writer is not None:
                self.active_writers.discard(upstream_writer)
                upstream_writer.close()
            self.active_writers.discard(client_writer)
            client_writer.close()
            logging.info("connection closed")

    async def _pump_requests(
        self, reader: asyncio.StreamReader, writer: asyncio.StreamWriter
    ) -> None:

        while not self.state.cut and not self.state.draining:
            chunk = await reader.read(65536)
            if not chunk or self.state.cut or self.state.draining:
                break
            writer.write(chunk)
            await writer.drain()

    async def _pump_responses(
        self, reader: asyncio.StreamReader, writer: asyncio.StreamWriter
    ) -> None:

        while not self.state.cut:
            chunk = await reader.read(65536)
            if not chunk:
                break
            delay = self.state.response_delay_seconds
            if delay > 0:
                deadline = asyncio.get_running_loop().time() + delay
                while not self.state.cut and self.state.response_delay_seconds > 0:
                    remaining = deadline - asyncio.get_running_loop().time()
                    if remaining <= 0:
                        break
                    await asyncio.sleep(min(0.1, remaining))
            if self.state.cut:
                break
            writer.write(chunk)
            await writer.drain()

    async def handle_control(
        self, reader: asyncio.StreamReader, writer: asyncio.StreamWriter
    ) -> None:

        try:
            header = await reader.readuntil(b"\r\n\r\n")
            if len(header) > 8192:
                raise ValueError("control header too large")
            lines = header.decode("iso-8859-1").split("\r\n")
            method, path, _ = lines[0].split(" ", 2)
            content_length = 0
            for line in lines[1:]:
                name, separator, value = line.partition(":")
                if separator and name.lower() == "content-length":
                    content_length = int(value)
            if content_length > 4096:
                raise ValueError("control body too large")
            body = await reader.readexactly(content_length) if content_length else b""
            if method == "GET" and path == "/state":
                status, payload = 200, self._public_state()
            elif method == "POST" and path == "/control":
                status, payload = self._update(json.loads(body or b"{}"))
            else:
                status, payload = 404, {"error": "not found"}
        except (ValueError, KeyError, TypeError, json.JSONDecodeError, asyncio.IncompleteReadError):
            status, payload = 400, {"error": "bad control request"}
        response_body = json.dumps(payload, separators=(",", ":")).encode("utf-8")
        writer.write(
            f"HTTP/1.1 {status} X\r\nContent-Type: application/json\r\n"
            f"Content-Length: {len(response_body)}\r\nConnection: close\r\n\r\n".encode("ascii")
            + response_body
        )
        await writer.drain()
        writer.close()
        await writer.wait_closed()

    def _public_state(self) -> dict[str, Any]:
        return {
            "responseDelaySeconds": self.state.response_delay_seconds,
            "draining": self.state.draining,
            "cut": self.state.cut,
            "activeConnections": len(self.active_writers),
        }

    def _update(self, body: Any) -> tuple[int, dict[str, Any]]:
        if not isinstance(body, dict):
            return 400, {"error": "object required"}
        delay = body.get("responseDelaySeconds", self.state.response_delay_seconds)
        draining = body.get("draining", self.state.draining)
        cut = body.get("cut", self.state.cut)
        if isinstance(delay, bool) or not isinstance(delay, (int, float)) or not 0 <= delay <= 60:
            return 400, {"error": "delay out of range"}
        if not isinstance(draining, bool):
            return 400, {"error": "draining must be boolean"}
        if not isinstance(cut, bool):
            return 400, {"error": "cut must be boolean"}
        self.state.response_delay_seconds = float(delay)
        self.state.draining = draining
        self.state.cut = cut
        if cut:
            for active in list(self.active_writers):
                active.transport.abort()
        return 200, self._public_state()

async def async_main() -> None:

    target_host = os.environ.get("MIXED_PROXY_TARGET_HOST", "control")
    target_port = int(os.environ.get("MIXED_PROXY_TARGET_PORT", "18080"))
    proxy = TopologyProxy(target_host, target_port)
    forward_server = await asyncio.start_server(proxy.handle_forward, "0.0.0.0", 18080)
    control_server = await asyncio.start_server(proxy.handle_control, "0.0.0.0", 18090)
    logging.info("proxy listeners ready")
    async with forward_server, control_server:
        await asyncio.gather(forward_server.serve_forever(), control_server.serve_forever())

def main() -> None:
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s")
    asyncio.run(async_main())

if __name__ == "__main__":
    main()
