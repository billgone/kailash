  # noqa: E501

from __future__ import annotations
import pprint
import re  # noqa: F401
import json

from pydantic import BaseModel, ConfigDict, Field, StrictStr
from typing import Any, ClassVar, Dict, List, Optional
from kailash_client.generated.models.binding_decl import BindingDecl
from kailash_client.generated.models.exchange_decl import ExchangeDecl
from kailash_client.generated.models.queue_decl import QueueDecl
from typing import Optional, Set
from typing_extensions import Self
from pydantic_core import to_jsonable_python

class RabbitmqSeedSpec(BaseModel):
     # noqa: E501
    bindings: Optional[List[BindingDecl]] = Field(default=None, description="Binding declarations with queue destinations (last pass of the fixed provision declaration order).")
    category: Optional[StrictStr] = 'rabbitmq'
    exchanges: Optional[List[ExchangeDecl]] = Field(default=None, description="Exchange declarations (first pass of the fixed provision declaration order).")
    queues: Optional[List[QueueDecl]] = Field(default=None, description="Queue declarations (second pass of the fixed provision declaration order).")
    __properties: ClassVar[List[str]] = ["bindings", "category", "exchanges", "queues"]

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
        if self.bindings:
            for _item_bindings in self.bindings:
                if _item_bindings:
                    _items.append(_item_bindings.to_dict())
            _dict['bindings'] = _items

        _items = []
        if self.exchanges:
            for _item_exchanges in self.exchanges:
                if _item_exchanges:
                    _items.append(_item_exchanges.to_dict())
            _dict['exchanges'] = _items

        _items = []
        if self.queues:
            for _item_queues in self.queues:
                if _item_queues:
                    _items.append(_item_queues.to_dict())
            _dict['queues'] = _items
        return _dict

    @classmethod
    def from_dict(cls, obj: Optional[Dict[str, Any]]) -> Optional[Self]:

        if obj is None:
            return None

        if not isinstance(obj, dict):
            return cls.model_validate(obj)

        _obj = cls.model_validate({
            "bindings": [BindingDecl.from_dict(_item) for _item in obj["bindings"]] if obj.get("bindings") is not None else None,
            "category": obj.get("category") if obj.get("category") is not None else 'rabbitmq',
            "exchanges": [ExchangeDecl.from_dict(_item) for _item in obj["exchanges"]] if obj.get("exchanges") is not None else None,
            "queues": [QueueDecl.from_dict(_item) for _item in obj["queues"]] if obj.get("queues") is not None else None
        })
        return _obj
