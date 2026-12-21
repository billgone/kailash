#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: MIT
#

from __future__ import annotations

from typing import Any

from kailash_client.credentials import Credentials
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
from kailash_client.generated.rest import RESTResponse

DEFAULT_BASE_URL = "http://localhost:18080"

class _KailashApiClient(ApiClient):

    def __init__(
        self, configuration: Configuration, request_timeout: float | None
    ) -> None:
        super().__init__(configuration)
        self._request_timeout = request_timeout

    def call_api(
        self,
        method: str,
        url: str,
        header_params: dict[str, Any] | None = None,
        body: Any = None,
        post_params: dict[str, Any] | None = None,
        _request_timeout: float | tuple[float, float] | None = None,
    ) -> RESTResponse:
        if _request_timeout is None:
            _request_timeout = self._request_timeout
        return super().call_api(
            method, url, header_params, body, post_params, _request_timeout=_request_timeout
        )

def _login(api_client: ApiClient, username: str, password: str) -> str:

    result = AuthControllerApi(api_client).login(
        LoginRequest(username=username, password=password)
    )
    if not result.token or not result.token.strip():
        raise RuntimeError("kailash login response missing token")
    return result.token

class KailashClient:

    def __init__(self, api_client: ApiClient) -> None:

        self.configuration = api_client.configuration
        self._api_client = api_client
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

    @classmethod
    def builder(
        cls,
        base_url: str = DEFAULT_BASE_URL,
        credentials: Credentials | None = None,
    ) -> KailashClientBuilder:

        if credentials is None:
            raise TypeError("kailash client: credentials 不能为空")
        return KailashClientBuilder(base_url, credentials)

    def login(self, username: str, password: str) -> None:

        token = _login(self._api_client, username, password)
        self._api_client.default_headers["Authorization"] = f"Bearer {token}"

    def logout(self) -> None:

        try:
            self.auth.logout()
        finally:
            self._api_client.default_headers.pop("Authorization", None)

class KailashClientBuilder:

    def __init__(self, base_url: str, credentials: Credentials) -> None:
        self._base_url = base_url
        self._credentials = credentials
        self._timeout: float | None = None

    def timeout(self, seconds: float) -> KailashClientBuilder:

        self._timeout = seconds
        return self

    def build(self) -> KailashClient:

        credentials = self._credentials
        api_client = _KailashApiClient(
            Configuration(host=self._base_url), self._timeout
        )
        if credentials.kind == "password":
            token = _login(api_client, credentials._username, credentials._password)  # noqa: SLF001
            api_client.default_headers["Authorization"] = f"Bearer {token}"
        elif credentials.kind == "token":
            api_client.default_headers["Authorization"] = f"Bearer {credentials._token}"  # noqa: SLF001
        return KailashClient(api_client)
