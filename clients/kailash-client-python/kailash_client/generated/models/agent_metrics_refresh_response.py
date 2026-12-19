  # noqa: E501

from __future__ import annotations
import pprint
import re  # noqa: F401
import json

from pydantic import BaseModel, ConfigDict, StrictInt
from typing import Any, ClassVar, Dict, List, Optional
from kailash_client.generated.models.agent_metrics_refresh_result import AgentMetricsRefreshResult
from typing import Optional, Set
from typing_extensions import Self
from pydantic_core import to_jsonable_python

class AgentMetricsRefreshResponse(BaseModel):
     # noqa: E501
    failed: Optional[StrictInt] = None
    results: Optional[List[AgentMetricsRefreshResult]] = None
    skipped: Optional[StrictInt] = None
    succeeded: Optional[StrictInt] = None
    __properties: ClassVar[List[str]] = ["failed", "results", "skipped", "succeeded"]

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
        if self.results:
            for _item_results in self.results:
                if _item_results:
                    _items.append(_item_results.to_dict())
            _dict['results'] = _items
        return _dict

    @classmethod
    def from_dict(cls, obj: Optional[Dict[str, Any]]) -> Optional[Self]:

        if obj is None:
            return None

        if not isinstance(obj, dict):
            return cls.model_validate(obj)

        _obj = cls.model_validate({
            "failed": obj.get("failed"),
            "results": [AgentMetricsRefreshResult.from_dict(_item) for _item in obj["results"]] if obj.get("results") is not None else None,
            "skipped": obj.get("skipped"),
            "succeeded": obj.get("succeeded")
        })
        return _obj
