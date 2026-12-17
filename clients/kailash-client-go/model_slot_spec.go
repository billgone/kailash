package kailashclient

import (
	"encoding/json"
	"fmt"
)

type SlotSpec struct {
	ChromeSlotSpec      *ChromeSlotSpec
	DemoSlotSpec        *DemoSlotSpec
	EsSlotSpec          *EsSlotSpec
	HatchetSlotSpec     *HatchetSlotSpec
	MinioSlotSpec       *MinioSlotSpec
	MysqlSlotSpec       *MysqlSlotSpec
	PgSlotSpec          *PgSlotSpec
	RabbitmqSlotSpec    *RabbitmqSlotSpec
	RedisNsSlotSpec     *RedisNsSlotSpec
	RedisPinnedSlotSpec *RedisPinnedSlotSpec
	RedisSlotSpec       *RedisSlotSpec
}

func ChromeSlotSpecAsSlotSpec(v *ChromeSlotSpec) SlotSpec {
	return SlotSpec{
		ChromeSlotSpec: v,
	}
}

func DemoSlotSpecAsSlotSpec(v *DemoSlotSpec) SlotSpec {
	return SlotSpec{
		DemoSlotSpec: v,
	}
}

func EsSlotSpecAsSlotSpec(v *EsSlotSpec) SlotSpec {
	return SlotSpec{
		EsSlotSpec: v,
	}
}

func HatchetSlotSpecAsSlotSpec(v *HatchetSlotSpec) SlotSpec {
	return SlotSpec{
		HatchetSlotSpec: v,
	}
}

func MinioSlotSpecAsSlotSpec(v *MinioSlotSpec) SlotSpec {
	return SlotSpec{
		MinioSlotSpec: v,
	}
}

func MysqlSlotSpecAsSlotSpec(v *MysqlSlotSpec) SlotSpec {
	return SlotSpec{
		MysqlSlotSpec: v,
	}
}

func PgSlotSpecAsSlotSpec(v *PgSlotSpec) SlotSpec {
	return SlotSpec{
		PgSlotSpec: v,
	}
}

func RabbitmqSlotSpecAsSlotSpec(v *RabbitmqSlotSpec) SlotSpec {
	return SlotSpec{
		RabbitmqSlotSpec: v,
	}
}

func RedisNsSlotSpecAsSlotSpec(v *RedisNsSlotSpec) SlotSpec {
	return SlotSpec{
		RedisNsSlotSpec: v,
	}
}

func RedisPinnedSlotSpecAsSlotSpec(v *RedisPinnedSlotSpec) SlotSpec {
	return SlotSpec{
		RedisPinnedSlotSpec: v,
	}
}

func RedisSlotSpecAsSlotSpec(v *RedisSlotSpec) SlotSpec {
	return SlotSpec{
		RedisSlotSpec: v,
	}
}

func (dst *SlotSpec) UnmarshalJSON(data []byte) error {
	var err error

	var jsonDict map[string]interface{}
	err = newStrictDecoder(data).Decode(&jsonDict)
	if err != nil {
		return fmt.Errorf("failed to unmarshal JSON into map for the discriminator lookup")
	}

	if jsonDict["category"] == "chrome" {
		err = newStrictDecoder(data).Decode(&dst.ChromeSlotSpec)
		if err == nil {
			return nil
		} else {
			dst.ChromeSlotSpec = nil
			return fmt.Errorf("failed to unmarshal SlotSpec as ChromeSlotSpec: %s", err.Error())
		}
	}

	if jsonDict["category"] == "demo" {
		err = newStrictDecoder(data).Decode(&dst.DemoSlotSpec)
		if err == nil {
			return nil
		} else {
			dst.DemoSlotSpec = nil
			return fmt.Errorf("failed to unmarshal SlotSpec as DemoSlotSpec: %s", err.Error())
		}
	}

	if jsonDict["category"] == "elasticsearch" {
		err = newStrictDecoder(data).Decode(&dst.EsSlotSpec)
		if err == nil {
			return nil
		} else {
			dst.EsSlotSpec = nil
			return fmt.Errorf("failed to unmarshal SlotSpec as EsSlotSpec: %s", err.Error())
		}
	}

	if jsonDict["category"] == "hatchet" {
		err = newStrictDecoder(data).Decode(&dst.HatchetSlotSpec)
		if err == nil {
			return nil
		} else {
			dst.HatchetSlotSpec = nil
			return fmt.Errorf("failed to unmarshal SlotSpec as HatchetSlotSpec: %s", err.Error())
		}
	}

	if jsonDict["category"] == "minio" {
		err = newStrictDecoder(data).Decode(&dst.MinioSlotSpec)
		if err == nil {
			return nil
		} else {
			dst.MinioSlotSpec = nil
			return fmt.Errorf("failed to unmarshal SlotSpec as MinioSlotSpec: %s", err.Error())
		}
	}

	if jsonDict["category"] == "mysql" {
		err = newStrictDecoder(data).Decode(&dst.MysqlSlotSpec)
		if err == nil {
			return nil
		} else {
			dst.MysqlSlotSpec = nil
			return fmt.Errorf("failed to unmarshal SlotSpec as MysqlSlotSpec: %s", err.Error())
		}
	}

	if jsonDict["category"] == "postgresql" {
		err = newStrictDecoder(data).Decode(&dst.PgSlotSpec)
		if err == nil {
			return nil
		} else {
			dst.PgSlotSpec = nil
			return fmt.Errorf("failed to unmarshal SlotSpec as PgSlotSpec: %s", err.Error())
		}
	}

	if jsonDict["category"] == "rabbitmq" {
		err = newStrictDecoder(data).Decode(&dst.RabbitmqSlotSpec)
		if err == nil {
			return nil
		} else {
			dst.RabbitmqSlotSpec = nil
			return fmt.Errorf("failed to unmarshal SlotSpec as RabbitmqSlotSpec: %s", err.Error())
		}
	}

	if jsonDict["category"] == "redis" {
		err = newStrictDecoder(data).Decode(&dst.RedisSlotSpec)
		if err == nil {
			return nil
		} else {
			dst.RedisSlotSpec = nil
			return fmt.Errorf("failed to unmarshal SlotSpec as RedisSlotSpec: %s", err.Error())
		}
	}

	if jsonDict["category"] == "redis-ns" {
		err = newStrictDecoder(data).Decode(&dst.RedisNsSlotSpec)
		if err == nil {
			return nil
		} else {
			dst.RedisNsSlotSpec = nil
			return fmt.Errorf("failed to unmarshal SlotSpec as RedisNsSlotSpec: %s", err.Error())
		}
	}

	if jsonDict["category"] == "redis-pinned" {
		err = newStrictDecoder(data).Decode(&dst.RedisPinnedSlotSpec)
		if err == nil {
			return nil
		} else {
			dst.RedisPinnedSlotSpec = nil
			return fmt.Errorf("failed to unmarshal SlotSpec as RedisPinnedSlotSpec: %s", err.Error())
		}
	}

	return fmt.Errorf("failed to unmarshal SlotSpec: oneOf discriminator 'category' value %v not in mapping", jsonDict["category"])
}

func (src SlotSpec) MarshalJSON() ([]byte, error) {
	if src.ChromeSlotSpec != nil {
		return json.Marshal(&src.ChromeSlotSpec)
	}

	if src.DemoSlotSpec != nil {
		return json.Marshal(&src.DemoSlotSpec)
	}

	if src.EsSlotSpec != nil {
		return json.Marshal(&src.EsSlotSpec)
	}

	if src.HatchetSlotSpec != nil {
		return json.Marshal(&src.HatchetSlotSpec)
	}

	if src.MinioSlotSpec != nil {
		return json.Marshal(&src.MinioSlotSpec)
	}

	if src.MysqlSlotSpec != nil {
		return json.Marshal(&src.MysqlSlotSpec)
	}

	if src.PgSlotSpec != nil {
		return json.Marshal(&src.PgSlotSpec)
	}

	if src.RabbitmqSlotSpec != nil {
		return json.Marshal(&src.RabbitmqSlotSpec)
	}

	if src.RedisNsSlotSpec != nil {
		return json.Marshal(&src.RedisNsSlotSpec)
	}

	if src.RedisPinnedSlotSpec != nil {
		return json.Marshal(&src.RedisPinnedSlotSpec)
	}

	if src.RedisSlotSpec != nil {
		return json.Marshal(&src.RedisSlotSpec)
	}

	return nil, nil
}

func (obj *SlotSpec) GetActualInstance() interface{} {
	if obj == nil {
		return nil
	}
	if obj.ChromeSlotSpec != nil {
		return obj.ChromeSlotSpec
	}

	if obj.DemoSlotSpec != nil {
		return obj.DemoSlotSpec
	}

	if obj.EsSlotSpec != nil {
		return obj.EsSlotSpec
	}

	if obj.HatchetSlotSpec != nil {
		return obj.HatchetSlotSpec
	}

	if obj.MinioSlotSpec != nil {
		return obj.MinioSlotSpec
	}

	if obj.MysqlSlotSpec != nil {
		return obj.MysqlSlotSpec
	}

	if obj.PgSlotSpec != nil {
		return obj.PgSlotSpec
	}

	if obj.RabbitmqSlotSpec != nil {
		return obj.RabbitmqSlotSpec
	}

	if obj.RedisNsSlotSpec != nil {
		return obj.RedisNsSlotSpec
	}

	if obj.RedisPinnedSlotSpec != nil {
		return obj.RedisPinnedSlotSpec
	}

	if obj.RedisSlotSpec != nil {
		return obj.RedisSlotSpec
	}

	return nil
}

func (obj SlotSpec) GetActualInstanceValue() interface{} {
	if obj.ChromeSlotSpec != nil {
		return *obj.ChromeSlotSpec
	}

	if obj.DemoSlotSpec != nil {
		return *obj.DemoSlotSpec
	}

	if obj.EsSlotSpec != nil {
		return *obj.EsSlotSpec
	}

	if obj.HatchetSlotSpec != nil {
		return *obj.HatchetSlotSpec
	}

	if obj.MinioSlotSpec != nil {
		return *obj.MinioSlotSpec
	}

	if obj.MysqlSlotSpec != nil {
		return *obj.MysqlSlotSpec
	}

	if obj.PgSlotSpec != nil {
		return *obj.PgSlotSpec
	}

	if obj.RabbitmqSlotSpec != nil {
		return *obj.RabbitmqSlotSpec
	}

	if obj.RedisNsSlotSpec != nil {
		return *obj.RedisNsSlotSpec
	}

	if obj.RedisPinnedSlotSpec != nil {
		return *obj.RedisPinnedSlotSpec
	}

	if obj.RedisSlotSpec != nil {
		return *obj.RedisSlotSpec
	}

	return nil
}

type NullableSlotSpec struct {
	value *SlotSpec
	isSet bool
}

func (v NullableSlotSpec) Get() *SlotSpec {
	return v.value
}

func (v *NullableSlotSpec) Set(val *SlotSpec) {
	v.value = val
	v.isSet = true
}

func (v NullableSlotSpec) IsSet() bool {
	return v.isSet
}

func (v *NullableSlotSpec) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableSlotSpec(val *SlotSpec) *NullableSlotSpec {
	return &NullableSlotSpec{value: val, isSet: true}
}

func (v NullableSlotSpec) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableSlotSpec) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
