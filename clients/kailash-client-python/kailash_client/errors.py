#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: MIT
#

from __future__ import annotations

import json

from kailash_client.generated.exceptions import ApiException

class KailashApiError(Exception):

    def __init__(self, *, status: int, message: str, message_key: str | None = None) -> None:
        super().__init__(f"HTTP {status}: {message}")
        self.status = status
        self.message = message
        self.message_key = message_key

    @classmethod
    def from_api_exception(cls, exc: ApiException) -> KailashApiError:

        status: int = exc.status if isinstance(exc.status, int) else 0
        body = _parse_error_body(exc.body)
        if body is not None:
            message = body.get("message")
            message_key = body.get("messageKey")
            return cls(
                status=status,
                message=message if isinstance(message, str) else _fallback(status, exc.reason),
                message_key=message_key if isinstance(message_key, str) else None,
            )
        return cls(status=status, message=_fallback(status, exc.reason))

def _parse_error_body(body: str | None) -> dict[str, object] | None:

    if not body:
        return None
    try:
        parsed: object = json.loads(body)
    except ValueError:
        return None
    return parsed if isinstance(parsed, dict) else None

def _fallback(status: int, reason: str | None) -> str:

    return reason if reason else f"HTTP {status}"
