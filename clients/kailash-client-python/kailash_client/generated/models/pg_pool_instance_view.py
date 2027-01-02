  # noqa: E501

from __future__ import annotations
import pprint
import re  # noqa: F401
import json

from pydantic import BaseModel, ConfigDict, Field, StrictFloat, StrictInt, StrictStr
from typing import Any, ClassVar, Dict, List, Optional, Union
from typing import Optional, Set
from typing_extensions import Self
from pydantic_core import to_jsonable_python

class PgPoolInstanceView(BaseModel):
     # noqa: E501
    capacity: Optional[StrictInt] = None
    instance_name: Optional[StrictStr] = Field(default=None, alias="instanceName")
    last_error: Optional[StrictStr] = Field(default=None, alias="lastError")
    oldest_wait_seconds: Optional[Union[StrictFloat, StrictInt]] = Field(default=None, alias="oldestWaitSeconds")
    pool_capacity: Optional[StrictInt] = Field(default=None, alias="poolCapacity")
    state_counts: Optional[Dict[str, StrictInt]] = Field(default=None, alias="stateCounts")
    __properties: ClassVar[List[str]] = ["capacity", "instanceName", "lastError", "oldestWaitSeconds", "poolCapacity", "stateCounts"]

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
        return _dict

    @classmethod
    def from_dict(cls, obj: Optional[Dict[str, Any]]) -> Optional[Self]:

        if obj is None:
            return None

        if not isinstance(obj, dict):
            return cls.model_validate(obj)

        _obj = cls.model_validate({
            "capacity": obj.get("capacity"),
            "instanceName": obj.get("instanceName"),
            "lastError": obj.get("lastError"),
            "oldestWaitSeconds": obj.get("oldestWaitSeconds"),
            "poolCapacity": obj.get("poolCapacity"),
            "stateCounts": obj.get("stateCounts")
        })
        return _obj
