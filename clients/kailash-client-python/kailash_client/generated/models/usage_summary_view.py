  # noqa: E501

from __future__ import annotations
import pprint
import re  # noqa: F401
import json

from pydantic import BaseModel, ConfigDict, Field, StrictInt, StrictStr
from typing import Any, ClassVar, Dict, List, Optional
from kailash_client.generated.models.latest_hour import LatestHour
from typing import Optional, Set
from typing_extensions import Self
from pydantic_core import to_jsonable_python

class UsageSummaryView(BaseModel):
     # noqa: E501
    acquire_count: Optional[StrictInt] = Field(default=None, alias="acquireCount")
    acquire_failure_count: Optional[StrictInt] = Field(default=None, alias="acquireFailureCount")
    avg_lifetime_ms: Optional[StrictInt] = Field(default=None, alias="avgLifetimeMs")
    latest_hour: Optional[LatestHour] = Field(default=None, alias="latestHour")
    max_lifetime_ms: Optional[StrictInt] = Field(default=None, alias="maxLifetimeMs")
    owner_user_id: Optional[StrictStr] = Field(default=None, alias="ownerUserId")
    release_count: Optional[StrictInt] = Field(default=None, alias="releaseCount")
    snapshot_bytes_total: Optional[StrictInt] = Field(default=None, alias="snapshotBytesTotal")
    snapshot_count: Optional[StrictInt] = Field(default=None, alias="snapshotCount")
    total_lifetime_ms: Optional[StrictInt] = Field(default=None, alias="totalLifetimeMs")
    username: Optional[StrictStr] = None
    __properties: ClassVar[List[str]] = ["acquireCount", "acquireFailureCount", "avgLifetimeMs", "latestHour", "maxLifetimeMs", "ownerUserId", "releaseCount", "snapshotBytesTotal", "snapshotCount", "totalLifetimeMs", "username"]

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

        if self.latest_hour:
            _dict['latestHour'] = self.latest_hour.to_dict()
        return _dict

    @classmethod
    def from_dict(cls, obj: Optional[Dict[str, Any]]) -> Optional[Self]:

        if obj is None:
            return None

        if not isinstance(obj, dict):
            return cls.model_validate(obj)

        _obj = cls.model_validate({
            "acquireCount": obj.get("acquireCount"),
            "acquireFailureCount": obj.get("acquireFailureCount"),
            "avgLifetimeMs": obj.get("avgLifetimeMs"),
            "latestHour": LatestHour.from_dict(obj["latestHour"]) if obj.get("latestHour") is not None else None,
            "maxLifetimeMs": obj.get("maxLifetimeMs"),
            "ownerUserId": obj.get("ownerUserId"),
            "releaseCount": obj.get("releaseCount"),
            "snapshotBytesTotal": obj.get("snapshotBytesTotal"),
            "snapshotCount": obj.get("snapshotCount"),
            "totalLifetimeMs": obj.get("totalLifetimeMs"),
            "username": obj.get("username")
        })
        return _obj
