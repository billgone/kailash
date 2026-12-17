package kailashclient

import (
	"encoding/json"
	"fmt"
)

type SeedSpec struct {
	DemoSeedSpec        *DemoSeedSpec
	EsSeedSpec          *EsSeedSpec
	MinioSeedSpec       *MinioSeedSpec
	MysqlSeedSpec       *MysqlSeedSpec
	PgSeedSpec          *PgSeedSpec
	RabbitmqSeedSpec    *RabbitmqSeedSpec
	RedisNsSeedSpec     *RedisNsSeedSpec
	RedisPinnedSeedSpec *RedisPinnedSeedSpec
	RedisSeedSpec       *RedisSeedSpec
}

func DemoSeedSpecAsSeedSpec(v *DemoSeedSpec) SeedSpec {
	return SeedSpec{
		DemoSeedSpec: v,
	}
}

func EsSeedSpecAsSeedSpec(v *EsSeedSpec) SeedSpec {
	return SeedSpec{
		EsSeedSpec: v,
	}
}

func MinioSeedSpecAsSeedSpec(v *MinioSeedSpec) SeedSpec {
	return SeedSpec{
		MinioSeedSpec: v,
	}
}

func MysqlSeedSpecAsSeedSpec(v *MysqlSeedSpec) SeedSpec {
	return SeedSpec{
		MysqlSeedSpec: v,
	}
}

func PgSeedSpecAsSeedSpec(v *PgSeedSpec) SeedSpec {
	return SeedSpec{
		PgSeedSpec: v,
	}
}

func RabbitmqSeedSpecAsSeedSpec(v *RabbitmqSeedSpec) SeedSpec {
	return SeedSpec{
		RabbitmqSeedSpec: v,
	}
}

func RedisNsSeedSpecAsSeedSpec(v *RedisNsSeedSpec) SeedSpec {
	return SeedSpec{
		RedisNsSeedSpec: v,
	}
}

func RedisPinnedSeedSpecAsSeedSpec(v *RedisPinnedSeedSpec) SeedSpec {
	return SeedSpec{
		RedisPinnedSeedSpec: v,
	}
}

func RedisSeedSpecAsSeedSpec(v *RedisSeedSpec) SeedSpec {
	return SeedSpec{
		RedisSeedSpec: v,
	}
}

func (dst *SeedSpec) UnmarshalJSON(data []byte) error {
	var err error

	var jsonDict map[string]interface{}
	err = newStrictDecoder(data).Decode(&jsonDict)
	if err != nil {
		return fmt.Errorf("failed to unmarshal JSON into map for the discriminator lookup")
	}

	if jsonDict["category"] == "demo" {
		err = newStrictDecoder(data).Decode(&dst.DemoSeedSpec)
		if err == nil {
			return nil
		} else {
			dst.DemoSeedSpec = nil
			return fmt.Errorf("failed to unmarshal SeedSpec as DemoSeedSpec: %s", err.Error())
		}
	}

	if jsonDict["category"] == "elasticsearch" {
		err = newStrictDecoder(data).Decode(&dst.EsSeedSpec)
		if err == nil {
			return nil
		} else {
			dst.EsSeedSpec = nil
			return fmt.Errorf("failed to unmarshal SeedSpec as EsSeedSpec: %s", err.Error())
		}
	}

	if jsonDict["category"] == "minio" {
		err = newStrictDecoder(data).Decode(&dst.MinioSeedSpec)
		if err == nil {
			return nil
		} else {
			dst.MinioSeedSpec = nil
			return fmt.Errorf("failed to unmarshal SeedSpec as MinioSeedSpec: %s", err.Error())
		}
	}

	if jsonDict["category"] == "mysql" {
		err = newStrictDecoder(data).Decode(&dst.MysqlSeedSpec)
		if err == nil {
			return nil
		} else {
			dst.MysqlSeedSpec = nil
			return fmt.Errorf("failed to unmarshal SeedSpec as MysqlSeedSpec: %s", err.Error())
		}
	}

	if jsonDict["category"] == "postgresql" {
		err = newStrictDecoder(data).Decode(&dst.PgSeedSpec)
		if err == nil {
			return nil
		} else {
			dst.PgSeedSpec = nil
			return fmt.Errorf("failed to unmarshal SeedSpec as PgSeedSpec: %s", err.Error())
		}
	}

	if jsonDict["category"] == "rabbitmq" {
		err = newStrictDecoder(data).Decode(&dst.RabbitmqSeedSpec)
		if err == nil {
			return nil
		} else {
			dst.RabbitmqSeedSpec = nil
			return fmt.Errorf("failed to unmarshal SeedSpec as RabbitmqSeedSpec: %s", err.Error())
		}
	}

	if jsonDict["category"] == "redis" {
		err = newStrictDecoder(data).Decode(&dst.RedisSeedSpec)
		if err == nil {
			return nil
		} else {
			dst.RedisSeedSpec = nil
			return fmt.Errorf("failed to unmarshal SeedSpec as RedisSeedSpec: %s", err.Error())
		}
	}

	if jsonDict["category"] == "redis-ns" {
		err = newStrictDecoder(data).Decode(&dst.RedisNsSeedSpec)
		if err == nil {
			return nil
		} else {
			dst.RedisNsSeedSpec = nil
			return fmt.Errorf("failed to unmarshal SeedSpec as RedisNsSeedSpec: %s", err.Error())
		}
	}

	if jsonDict["category"] == "redis-pinned" {
		err = newStrictDecoder(data).Decode(&dst.RedisPinnedSeedSpec)
		if err == nil {
			return nil
		} else {
			dst.RedisPinnedSeedSpec = nil
			return fmt.Errorf("failed to unmarshal SeedSpec as RedisPinnedSeedSpec: %s", err.Error())
		}
	}

	return fmt.Errorf("failed to unmarshal SeedSpec: oneOf discriminator 'category' value %v not in mapping", jsonDict["category"])
}

func (src SeedSpec) MarshalJSON() ([]byte, error) {
	if src.DemoSeedSpec != nil {
		return json.Marshal(&src.DemoSeedSpec)
	}

	if src.EsSeedSpec != nil {
		return json.Marshal(&src.EsSeedSpec)
	}

	if src.MinioSeedSpec != nil {
		return json.Marshal(&src.MinioSeedSpec)
	}

	if src.MysqlSeedSpec != nil {
		return json.Marshal(&src.MysqlSeedSpec)
	}

	if src.PgSeedSpec != nil {
		return json.Marshal(&src.PgSeedSpec)
	}

	if src.RabbitmqSeedSpec != nil {
		return json.Marshal(&src.RabbitmqSeedSpec)
	}

	if src.RedisNsSeedSpec != nil {
		return json.Marshal(&src.RedisNsSeedSpec)
	}

	if src.RedisPinnedSeedSpec != nil {
		return json.Marshal(&src.RedisPinnedSeedSpec)
	}

	if src.RedisSeedSpec != nil {
		return json.Marshal(&src.RedisSeedSpec)
	}

	return nil, nil
}

func (obj *SeedSpec) GetActualInstance() interface{} {
	if obj == nil {
		return nil
	}
	if obj.DemoSeedSpec != nil {
		return obj.DemoSeedSpec
	}

	if obj.EsSeedSpec != nil {
		return obj.EsSeedSpec
	}

	if obj.MinioSeedSpec != nil {
		return obj.MinioSeedSpec
	}

	if obj.MysqlSeedSpec != nil {
		return obj.MysqlSeedSpec
	}

	if obj.PgSeedSpec != nil {
		return obj.PgSeedSpec
	}

	if obj.RabbitmqSeedSpec != nil {
		return obj.RabbitmqSeedSpec
	}

	if obj.RedisNsSeedSpec != nil {
		return obj.RedisNsSeedSpec
	}

	if obj.RedisPinnedSeedSpec != nil {
		return obj.RedisPinnedSeedSpec
	}

	if obj.RedisSeedSpec != nil {
		return obj.RedisSeedSpec
	}

	return nil
}

func (obj SeedSpec) GetActualInstanceValue() interface{} {
	if obj.DemoSeedSpec != nil {
		return *obj.DemoSeedSpec
	}

	if obj.EsSeedSpec != nil {
		return *obj.EsSeedSpec
	}

	if obj.MinioSeedSpec != nil {
		return *obj.MinioSeedSpec
	}

	if obj.MysqlSeedSpec != nil {
		return *obj.MysqlSeedSpec
	}

	if obj.PgSeedSpec != nil {
		return *obj.PgSeedSpec
	}

	if obj.RabbitmqSeedSpec != nil {
		return *obj.RabbitmqSeedSpec
	}

	if obj.RedisNsSeedSpec != nil {
		return *obj.RedisNsSeedSpec
	}

	if obj.RedisPinnedSeedSpec != nil {
		return *obj.RedisPinnedSeedSpec
	}

	if obj.RedisSeedSpec != nil {
		return *obj.RedisSeedSpec
	}

	return nil
}

type NullableSeedSpec struct {
	value *SeedSpec
	isSet bool
}

func (v NullableSeedSpec) Get() *SeedSpec {
	return v.value
}

func (v *NullableSeedSpec) Set(val *SeedSpec) {
	v.value = val
	v.isSet = true
}

func (v NullableSeedSpec) IsSet() bool {
	return v.isSet
}

func (v *NullableSeedSpec) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableSeedSpec(val *SeedSpec) *NullableSeedSpec {
	return &NullableSeedSpec{value: val, isSet: true}
}

func (v NullableSeedSpec) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableSeedSpec) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
