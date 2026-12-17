package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &RedisSeedSpec{}

type RedisSeedSpec struct {
	Category *string `json:"category,omitempty"`

	Entries []SeedEntry `json:"entries,omitempty"`
}

func NewRedisSeedSpec() *RedisSeedSpec {
	this := RedisSeedSpec{}
	var category string = "redis"
	this.Category = &category
	return &this
}

func NewRedisSeedSpecWithDefaults() *RedisSeedSpec {
	this := RedisSeedSpec{}
	var category string = "redis"
	this.Category = &category
	return &this
}

func (o *RedisSeedSpec) GetCategory() string {
	if o == nil || IsNil(o.Category) {
		var ret string
		return ret
	}
	return *o.Category
}

func (o *RedisSeedSpec) GetCategoryOk() (*string, bool) {
	if o == nil || IsNil(o.Category) {
		return nil, false
	}
	return o.Category, true
}

func (o *RedisSeedSpec) HasCategory() bool {
	if o != nil && !IsNil(o.Category) {
		return true
	}

	return false
}

func (o *RedisSeedSpec) SetCategory(v string) {
	o.Category = &v
}

func (o *RedisSeedSpec) GetEntries() []SeedEntry {
	if o == nil || IsNil(o.Entries) {
		var ret []SeedEntry
		return ret
	}
	return o.Entries
}

func (o *RedisSeedSpec) GetEntriesOk() ([]SeedEntry, bool) {
	if o == nil || IsNil(o.Entries) {
		return nil, false
	}
	return o.Entries, true
}

func (o *RedisSeedSpec) HasEntries() bool {
	if o != nil && !IsNil(o.Entries) {
		return true
	}

	return false
}

func (o *RedisSeedSpec) SetEntries(v []SeedEntry) {
	o.Entries = v
}

func (o RedisSeedSpec) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o RedisSeedSpec) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.Category) {
		toSerialize["category"] = o.Category
	}
	if !IsNil(o.Entries) {
		toSerialize["entries"] = o.Entries
	}
	return toSerialize, nil
}

type NullableRedisSeedSpec struct {
	value *RedisSeedSpec
	isSet bool
}

func (v NullableRedisSeedSpec) Get() *RedisSeedSpec {
	return v.value
}

func (v *NullableRedisSeedSpec) Set(val *RedisSeedSpec) {
	v.value = val
	v.isSet = true
}

func (v NullableRedisSeedSpec) IsSet() bool {
	return v.isSet
}

func (v *NullableRedisSeedSpec) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableRedisSeedSpec(val *RedisSeedSpec) *NullableRedisSeedSpec {
	return &NullableRedisSeedSpec{value: val, isSet: true}
}

func (v NullableRedisSeedSpec) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableRedisSeedSpec) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
