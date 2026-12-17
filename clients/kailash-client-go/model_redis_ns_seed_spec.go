package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &RedisNsSeedSpec{}

type RedisNsSeedSpec struct {
	Category *string `json:"category,omitempty"`

	Entries []SeedEntry `json:"entries,omitempty"`
}

func NewRedisNsSeedSpec() *RedisNsSeedSpec {
	this := RedisNsSeedSpec{}
	var category string = "redis-ns"
	this.Category = &category
	return &this
}

func NewRedisNsSeedSpecWithDefaults() *RedisNsSeedSpec {
	this := RedisNsSeedSpec{}
	var category string = "redis-ns"
	this.Category = &category
	return &this
}

func (o *RedisNsSeedSpec) GetCategory() string {
	if o == nil || IsNil(o.Category) {
		var ret string
		return ret
	}
	return *o.Category
}

func (o *RedisNsSeedSpec) GetCategoryOk() (*string, bool) {
	if o == nil || IsNil(o.Category) {
		return nil, false
	}
	return o.Category, true
}

func (o *RedisNsSeedSpec) HasCategory() bool {
	if o != nil && !IsNil(o.Category) {
		return true
	}

	return false
}

func (o *RedisNsSeedSpec) SetCategory(v string) {
	o.Category = &v
}

func (o *RedisNsSeedSpec) GetEntries() []SeedEntry {
	if o == nil || IsNil(o.Entries) {
		var ret []SeedEntry
		return ret
	}
	return o.Entries
}

func (o *RedisNsSeedSpec) GetEntriesOk() ([]SeedEntry, bool) {
	if o == nil || IsNil(o.Entries) {
		return nil, false
	}
	return o.Entries, true
}

func (o *RedisNsSeedSpec) HasEntries() bool {
	if o != nil && !IsNil(o.Entries) {
		return true
	}

	return false
}

func (o *RedisNsSeedSpec) SetEntries(v []SeedEntry) {
	o.Entries = v
}

func (o RedisNsSeedSpec) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o RedisNsSeedSpec) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.Category) {
		toSerialize["category"] = o.Category
	}
	if !IsNil(o.Entries) {
		toSerialize["entries"] = o.Entries
	}
	return toSerialize, nil
}

type NullableRedisNsSeedSpec struct {
	value *RedisNsSeedSpec
	isSet bool
}

func (v NullableRedisNsSeedSpec) Get() *RedisNsSeedSpec {
	return v.value
}

func (v *NullableRedisNsSeedSpec) Set(val *RedisNsSeedSpec) {
	v.value = val
	v.isSet = true
}

func (v NullableRedisNsSeedSpec) IsSet() bool {
	return v.isSet
}

func (v *NullableRedisNsSeedSpec) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableRedisNsSeedSpec(val *RedisNsSeedSpec) *NullableRedisNsSeedSpec {
	return &NullableRedisNsSeedSpec{value: val, isSet: true}
}

func (v NullableRedisNsSeedSpec) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableRedisNsSeedSpec) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
