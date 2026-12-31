#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: MIT
#

from __future__ import annotations

import threading
from datetime import datetime

from kailash_client.client import KailashClient
from kailash_client.generated.models import AcquireRequest, Slot, SlotCredentials

class SlotStateError(RuntimeError):

    def __init__(self, slot_id: str, state: str) -> None:
        super().__init__(f"kailash slot {slot_id} is {state.lower()}")
        self.slot_id = slot_id
        self.state = state

def _mask_auth_url(url: str) -> str:

    scheme_end = url.find("://")
    if scheme_end < 0:
        return url
    authority_start = scheme_end + 3
    authority_end = len(url)
    for index in range(authority_start, len(url)):
        if url[index] in "/?#":
            authority_end = index
            break
    authority = url[authority_start:authority_end]
    at = authority.rfind("@")
    if at >= 0:
        authority = f"***@{authority[at + 1:]}"
    masked = url[:authority_start] + authority + url[authority_end:]

    query_start = masked.find("?")
    first_fragment = masked.find("#")
    if query_start < 0 or (0 <= first_fragment < query_start):
        return masked
    fragment_start = first_fragment
    query_end = len(masked) if fragment_start < 0 else fragment_start
    pairs = masked[query_start + 1:query_end].split("&")
    for index, pair in enumerate(pairs):
        key, separator, _ = pair.partition("=")
        if separator and key in ("user", "password"):
            pairs[index] = f"{key}=***"
    return masked[:query_start + 1] + "&".join(pairs) + masked[query_end:]

def _mask_credentials(credentials: SlotCredentials | None) -> str:

    if credentials is None:
        return "null"
    values = []
    for key in ("username", "password", "token"):
        value = getattr(credentials, key)
        values.append(f"{key}={'***' if value else 'null'}")
    return ", ".join(values)

class KailashSlot:

    def __init__(self, client: KailashClient, slot: Slot) -> None:
        self._client = client
        self.slot = slot
        self._state = "ACTIVE"
        self._lock = threading.Lock()

    @classmethod
    def acquire(cls, client: KailashClient, acquire_request: AcquireRequest) -> KailashSlot:

        slot = client.slots.acquire(acquire_request)
        return cls(client, slot)

    @property
    def slot_id(self) -> str:
        return self.slot.slot_id

    @property
    def resource_name(self) -> str:
        return self.slot.resource_name

    @property
    def expires_at(self) -> datetime:
        return self.slot.expires_at

    def release(self) -> None:

        with self._lock:
            if self._state != "ACTIVE":
                raise SlotStateError(self.slot_id, self._state)
            self._state = "RELEASING"
        try:
            self._client.slots.release(self.slot_id)
            self._state = "RELEASED"
        except Exception:
            self._state = "ACTIVE"
            raise

    def _render(self) -> str:
        urls = self.slot.urls
        rendered_urls = "null"
        if urls is not None:
            entries = []
            for key, value in urls.items():
                rendered_value = _mask_auth_url(value) if key.endswith("Auth") else value
                entries.append(f"{key}={rendered_value}")
            rendered_urls = "{" + ", ".join(entries) + "}"
        return (
            f"KailashSlot(slot_id={self.slot_id}, resource_name={self.resource_name}, "
            f"expires_at={self.expires_at.isoformat()}, urls={rendered_urls}, "
            f"credentials={_mask_credentials(self.slot.credentials)})"
        )

    def __repr__(self) -> str:
        return self._render()
