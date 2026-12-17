  # noqa: E501

from __future__ import annotations
import pprint
import re  # noqa: F401
import json

from pydantic import BaseModel, ConfigDict
from typing import Any, ClassVar, Dict, List, Optional
from kailash_client.generated.models.page_metadata import PageMetadata
from kailash_client.generated.models.slot_view import SlotView
from typing import Optional, Set
from typing_extensions import Self
from pydantic_core import to_jsonable_python

class PagedModelSlotView(BaseModel):
     # noqa: E501
    content: Optional[List[SlotView]] = None
    page: Optional[PageMetadata] = None
    __properties: ClassVar[List[str]] = ["content", "page"]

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
        if self.content:
            for _item_content in self.content:
                if _item_content:
                    _items.append(_item_content.to_dict())
            _dict['content'] = _items

        if self.page:
            _dict['page'] = self.page.to_dict()
        return _dict

    @classmethod
    def from_dict(cls, obj: Optional[Dict[str, Any]]) -> Optional[Self]:

        if obj is None:
            return None

        if not isinstance(obj, dict):
            return cls.model_validate(obj)

        _obj = cls.model_validate({
            "content": [SlotView.from_dict(_item) for _item in obj["content"]] if obj.get("content") is not None else None,
            "page": PageMetadata.from_dict(obj["page"]) if obj.get("page") is not None else None
        })
        return _obj
