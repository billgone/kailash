#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: MIT
#

from __future__ import annotations

import base64

from kailash_client.generated import ApiClient, Configuration
from kailash_client.generated.api.audit_controller_api import AuditControllerApi
from kailash_client.generated.api.auth_controller_api import AuthControllerApi
from kailash_client.generated.api.category_controller_api import CategoryControllerApi
from kailash_client.generated.api.cdp_discovery_controller_api import (
    CdpDiscoveryControllerApi,
)
from kailash_client.generated.api.instance_controller_api import InstanceControllerApi
from kailash_client.generated.api.probe_controller_api import ProbeControllerApi
from kailash_client.generated.api.slot_controller_api import SlotControllerApi
from kailash_client.generated.api.slot_list_controller_api import SlotListControllerApi
from kailash_client.generated.api.snapshot_controller_api import SnapshotControllerApi
from kailash_client.generated.api.user_controller_api import UserControllerApi
from kailash_client.generated.models.login_request import LoginRequest

DEFAULT_BASE_URL = "http://localhost:18080"

class KailashClient:
    def __init__(
        self,
        base_url: str = DEFAULT_BASE_URL,
        auth: tuple[str, str] | None = None,
    ) -> None:
        self.configuration = Configuration(host=base_url)
        self._basic: str | None = (
            "Basic " + base64.b64encode(f"{auth[0]}:{auth[1]}".encode()).decode()
            if auth is not None
            else None
        )
        self._api_client = (
            ApiClient(self.configuration, header_name="Authorization", header_value=self._basic)
            if self._basic is not None
            else ApiClient(self.configuration)
        )
        self.auth = AuthControllerApi(self._api_client)
        self.audit = AuditControllerApi(self._api_client)
        self.categories = CategoryControllerApi(self._api_client)
        self.cdp = CdpDiscoveryControllerApi(self._api_client)
        self.instances = InstanceControllerApi(self._api_client)
        self.probes = ProbeControllerApi(self._api_client)
        self.slots = SlotControllerApi(self._api_client)
        self.slot_list = SlotListControllerApi(self._api_client)
        self.snapshots = SnapshotControllerApi(self._api_client)
        self.users = UserControllerApi(self._api_client)

    def login(self, username: str, password: str) -> None:
        result = self.auth.login(LoginRequest(username=username, password=password))
        if not result.token:

            raise RuntimeError("kailash login response missing token")
        self._api_client.default_headers["Authorization"] = f"Bearer {result.token}"

    def logout(self) -> None:
        try:
            self.auth.logout()
        finally:
            if self._basic is not None:
                self._api_client.default_headers["Authorization"] = self._basic
            else:
                self._api_client.default_headers.pop("Authorization", None)
