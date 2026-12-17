  # noqa: E501

from __future__ import annotations
import pprint
import re  # noqa: F401
import json

from datetime import datetime
from pydantic import BaseModel, ConfigDict, Field, StrictInt, StrictStr
from typing import Any, ClassVar, Dict, List, Optional
from kailash_client.generated.models.json_node import JsonNode
from typing import Optional, Set
from typing_extensions import Self
from pydantic_core import to_jsonable_python

class AuditEventView(BaseModel):
     # noqa: E501
    agent_id: Optional[StrictStr] = Field(default=None, alias="agentId")
    caller_app: Optional[StrictStr] = Field(default=None, alias="callerApp")
    caller_run: Optional[StrictStr] = Field(default=None, alias="callerRun")
    category: Optional[StrictStr] = None
    detail: Optional[JsonNode] = None
    duration_ms: Optional[StrictInt] = Field(default=None, alias="durationMs")
    event_type: Optional[StrictStr] = Field(default=None, alias="eventType")
    execution_pool: Optional[StrictStr] = Field(default=None, alias="executionPool")
    failure_reason: Optional[StrictStr] = Field(default=None, alias="failureReason")
    id: Optional[StrictInt] = None
    occurred_at: Optional[datetime] = Field(default=None, alias="occurredAt")
    operator: Optional[StrictStr] = None
    outcome: Optional[StrictStr] = None
    owner_user_id: Optional[StrictStr] = Field(default=None, alias="ownerUserId")
    resource_name: Optional[StrictStr] = Field(default=None, alias="resourceName")
    slot_id: Optional[StrictStr] = Field(default=None, alias="slotId")
    slot_lifetime_ms: Optional[StrictInt] = Field(default=None, alias="slotLifetimeMs")
    snapshot_id: Optional[StrictStr] = Field(default=None, alias="snapshotId")
    tenant_id: Optional[StrictStr] = Field(default=None, alias="tenantId")
    trigger_source: Optional[StrictStr] = Field(default=None, alias="triggerSource")
    __properties: ClassVar[List[str]] = ["agentId", "callerApp", "callerRun", "category", "detail", "durationMs", "eventType", "executionPool", "failureReason", "id", "occurredAt", "operator", "outcome", "ownerUserId", "resourceName", "slotId", "slotLifetimeMs", "snapshotId", "tenantId", "triggerSource"]

    model_config = ConfigDict(
        validate_by_name=True,
        validate_by_alias=True,
        validate_assignment=True,
        protected_namespaces=(),
    )

    def to_str(self) -> str:

        return pprint.pformat(self.model_dump(by_alias=True))

    def to_json(self) -> str:

        return json.dumps(to_jsonable_python(self.to_dict()))

    @classmethod
    def from_json(cls, json_str: str) -> Optional[Self]:

        return cls.from_dict(json.loads(json_str))

    def to_dict(self) -> Dict[str, Any]:

        excluded_fields: Set[str] = set([
        ])

        _dict = self.model_dump(
            by_alias=True,
            exclude=excluded_fields,
            exclude_none=True,
        )

        if self.detail:
            _dict['detail'] = self.detail.to_dict()
        return _dict

    @classmethod
    def from_dict(cls, obj: Optional[Dict[str, Any]]) -> Optional[Self]:

        if obj is None:
            return None

        if not isinstance(obj, dict):
            return cls.model_validate(obj)

        _obj = cls.model_validate({
            "agentId": obj.get("agentId"),
            "callerApp": obj.get("callerApp"),
            "callerRun": obj.get("callerRun"),
            "category": obj.get("category"),
            "detail": JsonNode.from_dict(obj["detail"]) if obj.get("detail") is not None else None,
            "durationMs": obj.get("durationMs"),
            "eventType": obj.get("eventType"),
            "executionPool": obj.get("executionPool"),
            "failureReason": obj.get("failureReason"),
            "id": obj.get("id"),
            "occurredAt": obj.get("occurredAt"),
            "operator": obj.get("operator"),
            "outcome": obj.get("outcome"),
            "ownerUserId": obj.get("ownerUserId"),
            "resourceName": obj.get("resourceName"),
            "slotId": obj.get("slotId"),
            "slotLifetimeMs": obj.get("slotLifetimeMs"),
            "snapshotId": obj.get("snapshotId"),
            "tenantId": obj.get("tenantId"),
            "triggerSource": obj.get("triggerSource")
        })
        return _obj
