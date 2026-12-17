  # noqa: E501

from __future__ import annotations
import pprint
import re  # noqa: F401
import json

from pydantic import BaseModel, ConfigDict, Field, StrictInt, StrictStr
from typing import Any, ClassVar, Dict, List, Optional
from typing import Optional, Set
from typing_extensions import Self
from pydantic_core import to_jsonable_python

class RedisConnection(BaseModel):
     # noqa: E501
    category: Optional[StrictStr] = 'redis'
    channel_prefix: Optional[StrictStr] = Field(default=None, description="The pub/sub channel prefix the driver writes back (kg_<8hex> — 8 random hex chars with hyphens replaced by underscores; nullable = none).", alias="channelPrefix")
    db: Optional[StrictInt] = Field(default=None, description="The slot's db index (the resource name as a number).")
    host: Optional[StrictStr] = Field(default=None, description="Host of the resource endpoint (null for categories without a network resource).")
    port: Optional[StrictInt] = Field(default=None, description="Port of the resource endpoint (null for categories without a network resource).")
    scheme: Optional[StrictStr] = Field(default=None, description="URL scheme for the resource protocol (postgresql / mysql / amqp / redis / http; null for schemes-less categories such as hatchet gRPC).")
    __properties: ClassVar[List[str]] = ["category", "channelPrefix", "db", "host", "port", "scheme"]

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
            "category": obj.get("category") if obj.get("category") is not None else 'redis',
            "channelPrefix": obj.get("channelPrefix"),
            "db": obj.get("db"),
            "host": obj.get("host"),
            "port": obj.get("port"),
            "scheme": obj.get("scheme")
        })
        return _obj
