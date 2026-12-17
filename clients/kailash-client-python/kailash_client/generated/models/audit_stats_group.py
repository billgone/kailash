  # noqa: E501

from __future__ import annotations
import pprint
import re  # noqa: F401
import json

from pydantic import BaseModel, ConfigDict, Field, StrictInt, StrictStr
from typing import Any, ClassVar, Dict, List, Optional
from kailash_client.generated.models.audit_stats_bucket import AuditStatsBucket
from typing import Optional, Set
from typing_extensions import Self
from pydantic_core import to_jsonable_python

class AuditStatsGroup(BaseModel):
     # noqa: E501
    acquire_count: Optional[StrictInt] = Field(default=None, alias="acquireCount")
    acquire_failure_count: Optional[StrictInt] = Field(default=None, alias="acquireFailureCount")
    avg_lifetime_ms: Optional[StrictInt] = Field(default=None, alias="avgLifetimeMs")
    buckets: Optional[List[AuditStatsBucket]] = None
    key: Optional[StrictStr] = None
    max_lifetime_ms: Optional[StrictInt] = Field(default=None, alias="maxLifetimeMs")
    release_count: Optional[StrictInt] = Field(default=None, alias="releaseCount")
    total_lifetime_ms: Optional[StrictInt] = Field(default=None, alias="totalLifetimeMs")
    __properties: ClassVar[List[str]] = ["acquireCount", "acquireFailureCount", "avgLifetimeMs", "buckets", "key", "maxLifetimeMs", "releaseCount", "totalLifetimeMs"]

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

        _items = []
        if self.buckets:
            for _item_buckets in self.buckets:
                if _item_buckets:
                    _items.append(_item_buckets.to_dict())
            _dict['buckets'] = _items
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
            "buckets": [AuditStatsBucket.from_dict(_item) for _item in obj["buckets"]] if obj.get("buckets") is not None else None,
            "key": obj.get("key"),
            "maxLifetimeMs": obj.get("maxLifetimeMs"),
            "releaseCount": obj.get("releaseCount"),
            "totalLifetimeMs": obj.get("totalLifetimeMs")
        })
        return _obj
