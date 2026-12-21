#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: MIT
#

from __future__ import annotations

from dataclasses import dataclass
from typing import Literal

@dataclass(frozen=True, repr=False)
class Credentials:

    _kind: Literal["password", "token", "none"]
    _username: str = ""
    _password: str = ""
    _token: str = ""

    def __post_init__(self) -> None:

        if self._kind == "password":
            valid = bool(self._username) and bool(self._password) and not self._token
        elif self._kind == "token":
            if not (self._token or "").strip():
                raise ValueError(
                    "kailash credentials: token is required (empty and blank are rejected)"
                )
            valid = not self._username and not self._password
        elif self._kind == "none":
            valid = not (self._username or self._password or self._token)
        else:
            raise ValueError("kailash credentials: invalid kind")
        if not valid:
            raise ValueError("kailash credentials: fields do not match kind")

    @property
    def kind(self) -> Literal["password", "token", "none"]:

        return self._kind

    @classmethod
    def password(cls, username: str, password: str) -> Credentials:

        return cls(_kind="password", _username=username, _password=password)

    @classmethod
    def token(cls, token: str) -> Credentials:

        return cls(_kind="token", _token=token)

    @classmethod
    def none(cls) -> Credentials:

        return cls(_kind="none")
