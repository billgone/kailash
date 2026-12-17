  # noqa: E501

from __future__ import annotations
import json
import pprint
from pydantic import BaseModel, ConfigDict, Field, StrictStr, ValidationError, field_validator
from typing import Any, List, Optional
from kailash_client.generated.models.chrome_slot_spec import ChromeSlotSpec
from kailash_client.generated.models.demo_slot_spec import DemoSlotSpec
from kailash_client.generated.models.es_slot_spec import EsSlotSpec
from kailash_client.generated.models.hatchet_slot_spec import HatchetSlotSpec
from kailash_client.generated.models.minio_slot_spec import MinioSlotSpec
from kailash_client.generated.models.mysql_slot_spec import MysqlSlotSpec
from kailash_client.generated.models.pg_slot_spec import PgSlotSpec
from kailash_client.generated.models.rabbitmq_slot_spec import RabbitmqSlotSpec
from kailash_client.generated.models.redis_ns_slot_spec import RedisNsSlotSpec
from kailash_client.generated.models.redis_pinned_slot_spec import RedisPinnedSlotSpec
from kailash_client.generated.models.redis_slot_spec import RedisSlotSpec
from pydantic import StrictStr, Field
from typing import Union, List, Set, Optional, Dict
from typing_extensions import Literal, Self

SLOTSPEC_ONE_OF_SCHEMAS = ["ChromeSlotSpec", "DemoSlotSpec", "EsSlotSpec", "HatchetSlotSpec", "MinioSlotSpec", "MysqlSlotSpec", "PgSlotSpec", "RabbitmqSlotSpec", "RedisNsSlotSpec", "RedisPinnedSlotSpec", "RedisSlotSpec"]

class SlotSpec(BaseModel):

    oneof_schema_1_validator: Optional[ChromeSlotSpec] = None

    oneof_schema_2_validator: Optional[DemoSlotSpec] = None

    oneof_schema_3_validator: Optional[EsSlotSpec] = None

    oneof_schema_4_validator: Optional[HatchetSlotSpec] = None

    oneof_schema_5_validator: Optional[MinioSlotSpec] = None

    oneof_schema_6_validator: Optional[MysqlSlotSpec] = None

    oneof_schema_7_validator: Optional[PgSlotSpec] = None

    oneof_schema_8_validator: Optional[RabbitmqSlotSpec] = None

    oneof_schema_9_validator: Optional[RedisSlotSpec] = None

    oneof_schema_10_validator: Optional[RedisNsSlotSpec] = None

    oneof_schema_11_validator: Optional[RedisPinnedSlotSpec] = None
    actual_instance: Optional[Union[ChromeSlotSpec, DemoSlotSpec, EsSlotSpec, HatchetSlotSpec, MinioSlotSpec, MysqlSlotSpec, PgSlotSpec, RabbitmqSlotSpec, RedisNsSlotSpec, RedisPinnedSlotSpec, RedisSlotSpec]] = None
    one_of_schemas: Set[str] = { "ChromeSlotSpec", "DemoSlotSpec", "EsSlotSpec", "HatchetSlotSpec", "MinioSlotSpec", "MysqlSlotSpec", "PgSlotSpec", "RabbitmqSlotSpec", "RedisNsSlotSpec", "RedisPinnedSlotSpec", "RedisSlotSpec" }

    model_config = ConfigDict(
        validate_assignment=True,
        protected_namespaces=(),
    )

    discriminator_value_class_map: Dict[str, str] = {
    }

    def __init__(self, *args, **kwargs) -> None:
        if args:
            if len(args) > 1:
                raise ValueError("If a position argument is used, only 1 is allowed to set `actual_instance`")
            if kwargs:
                raise ValueError("If a position argument is used, keyword arguments cannot be used.")
            super().__init__(actual_instance=args[0])
        else:
            super().__init__(**kwargs)

    @field_validator('actual_instance')
    def actual_instance_must_validate_oneof(cls, v):
        instance = SlotSpec.model_construct()
        error_messages = []
        match = 0

        if not isinstance(v, ChromeSlotSpec):
            error_messages.append(f"Error! Input type `{type(v)}` is not `ChromeSlotSpec`")
        else:
            match += 1

        if not isinstance(v, DemoSlotSpec):
            error_messages.append(f"Error! Input type `{type(v)}` is not `DemoSlotSpec`")
        else:
            match += 1

        if not isinstance(v, EsSlotSpec):
            error_messages.append(f"Error! Input type `{type(v)}` is not `EsSlotSpec`")
        else:
            match += 1

        if not isinstance(v, HatchetSlotSpec):
            error_messages.append(f"Error! Input type `{type(v)}` is not `HatchetSlotSpec`")
        else:
            match += 1

        if not isinstance(v, MinioSlotSpec):
            error_messages.append(f"Error! Input type `{type(v)}` is not `MinioSlotSpec`")
        else:
            match += 1

        if not isinstance(v, MysqlSlotSpec):
            error_messages.append(f"Error! Input type `{type(v)}` is not `MysqlSlotSpec`")
        else:
            match += 1

        if not isinstance(v, PgSlotSpec):
            error_messages.append(f"Error! Input type `{type(v)}` is not `PgSlotSpec`")
        else:
            match += 1

        if not isinstance(v, RabbitmqSlotSpec):
            error_messages.append(f"Error! Input type `{type(v)}` is not `RabbitmqSlotSpec`")
        else:
            match += 1

        if not isinstance(v, RedisSlotSpec):
            error_messages.append(f"Error! Input type `{type(v)}` is not `RedisSlotSpec`")
        else:
            match += 1

        if not isinstance(v, RedisNsSlotSpec):
            error_messages.append(f"Error! Input type `{type(v)}` is not `RedisNsSlotSpec`")
        else:
            match += 1

        if not isinstance(v, RedisPinnedSlotSpec):
            error_messages.append(f"Error! Input type `{type(v)}` is not `RedisPinnedSlotSpec`")
        else:
            match += 1
        if match > 1:

            raise ValueError("Multiple matches found when setting `actual_instance` in SlotSpec with oneOf schemas: ChromeSlotSpec, DemoSlotSpec, EsSlotSpec, HatchetSlotSpec, MinioSlotSpec, MysqlSlotSpec, PgSlotSpec, RabbitmqSlotSpec, RedisNsSlotSpec, RedisPinnedSlotSpec, RedisSlotSpec. Details: " + ", ".join(error_messages))
        elif match == 0:

            raise ValueError("No match found when setting `actual_instance` in SlotSpec with oneOf schemas: ChromeSlotSpec, DemoSlotSpec, EsSlotSpec, HatchetSlotSpec, MinioSlotSpec, MysqlSlotSpec, PgSlotSpec, RabbitmqSlotSpec, RedisNsSlotSpec, RedisPinnedSlotSpec, RedisSlotSpec. Details: " + ", ".join(error_messages))
        else:
            return v

    @classmethod
    def from_dict(cls, obj: Union[str, Dict[str, Any]]) -> Self:
        return cls.from_json(json.dumps(obj))

    @classmethod
    def from_json(cls, json_str: str) -> Self:

        instance = cls.model_construct()
        error_messages = []
        match = 0

        _data_type = json.loads(json_str).get("category")
        if not _data_type:
            raise ValueError("Failed to lookup data type from the field `category` in the input.")

        if _data_type == "chrome":
            instance.actual_instance = ChromeSlotSpec.from_json(json_str)
            return instance

        if _data_type == "demo":
            instance.actual_instance = DemoSlotSpec.from_json(json_str)
            return instance

        if _data_type == "elasticsearch":
            instance.actual_instance = EsSlotSpec.from_json(json_str)
            return instance

        if _data_type == "hatchet":
            instance.actual_instance = HatchetSlotSpec.from_json(json_str)
            return instance

        if _data_type == "minio":
            instance.actual_instance = MinioSlotSpec.from_json(json_str)
            return instance

        if _data_type == "mysql":
            instance.actual_instance = MysqlSlotSpec.from_json(json_str)
            return instance

        if _data_type == "postgresql":
            instance.actual_instance = PgSlotSpec.from_json(json_str)
            return instance

        if _data_type == "rabbitmq":
            instance.actual_instance = RabbitmqSlotSpec.from_json(json_str)
            return instance

        if _data_type == "redis":
            instance.actual_instance = RedisSlotSpec.from_json(json_str)
            return instance

        if _data_type == "redis-ns":
            instance.actual_instance = RedisNsSlotSpec.from_json(json_str)
            return instance

        if _data_type == "redis-pinned":
            instance.actual_instance = RedisPinnedSlotSpec.from_json(json_str)
            return instance

        try:
            instance.actual_instance = ChromeSlotSpec.from_json(json_str)
            match += 1
        except (ValidationError, ValueError) as e:
            error_messages.append(str(e))

        try:
            instance.actual_instance = DemoSlotSpec.from_json(json_str)
            match += 1
        except (ValidationError, ValueError) as e:
            error_messages.append(str(e))

        try:
            instance.actual_instance = EsSlotSpec.from_json(json_str)
            match += 1
        except (ValidationError, ValueError) as e:
            error_messages.append(str(e))

        try:
            instance.actual_instance = HatchetSlotSpec.from_json(json_str)
            match += 1
        except (ValidationError, ValueError) as e:
            error_messages.append(str(e))

        try:
            instance.actual_instance = MinioSlotSpec.from_json(json_str)
            match += 1
        except (ValidationError, ValueError) as e:
            error_messages.append(str(e))

        try:
            instance.actual_instance = MysqlSlotSpec.from_json(json_str)
            match += 1
        except (ValidationError, ValueError) as e:
            error_messages.append(str(e))

        try:
            instance.actual_instance = PgSlotSpec.from_json(json_str)
            match += 1
        except (ValidationError, ValueError) as e:
            error_messages.append(str(e))

        try:
            instance.actual_instance = RabbitmqSlotSpec.from_json(json_str)
            match += 1
        except (ValidationError, ValueError) as e:
            error_messages.append(str(e))

        try:
            instance.actual_instance = RedisSlotSpec.from_json(json_str)
            match += 1
        except (ValidationError, ValueError) as e:
            error_messages.append(str(e))

        try:
            instance.actual_instance = RedisNsSlotSpec.from_json(json_str)
            match += 1
        except (ValidationError, ValueError) as e:
            error_messages.append(str(e))

        try:
            instance.actual_instance = RedisPinnedSlotSpec.from_json(json_str)
            match += 1
        except (ValidationError, ValueError) as e:
            error_messages.append(str(e))

        if match > 1:

            raise ValueError("Multiple matches found when deserializing the JSON string into SlotSpec with oneOf schemas: ChromeSlotSpec, DemoSlotSpec, EsSlotSpec, HatchetSlotSpec, MinioSlotSpec, MysqlSlotSpec, PgSlotSpec, RabbitmqSlotSpec, RedisNsSlotSpec, RedisPinnedSlotSpec, RedisSlotSpec. Details: " + ", ".join(error_messages))
        elif match == 0:

            raise ValueError("No match found when deserializing the JSON string into SlotSpec with oneOf schemas: ChromeSlotSpec, DemoSlotSpec, EsSlotSpec, HatchetSlotSpec, MinioSlotSpec, MysqlSlotSpec, PgSlotSpec, RabbitmqSlotSpec, RedisNsSlotSpec, RedisPinnedSlotSpec, RedisSlotSpec. Details: " + ", ".join(error_messages))
        else:
            return instance

    def to_json(self) -> str:

        if self.actual_instance is None:
            return "null"

        if hasattr(self.actual_instance, "to_json") and callable(self.actual_instance.to_json):
            return self.actual_instance.to_json()
        else:
            return json.dumps(self.actual_instance)

    def to_dict(self) -> Optional[Union[Dict[str, Any], ChromeSlotSpec, DemoSlotSpec, EsSlotSpec, HatchetSlotSpec, MinioSlotSpec, MysqlSlotSpec, PgSlotSpec, RabbitmqSlotSpec, RedisNsSlotSpec, RedisPinnedSlotSpec, RedisSlotSpec]]:

        if self.actual_instance is None:
            return None

        if hasattr(self.actual_instance, "to_dict") and callable(self.actual_instance.to_dict):
            return self.actual_instance.to_dict()
        else:

            return self.actual_instance

    def to_str(self) -> str:

        return pprint.pformat(self.model_dump())
