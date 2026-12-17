package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &RedisPinnedSeedSpec{}

type RedisPinnedSeedSpec struct {
	Category *string `json:"category,omitempty"`

	Entries []SeedEntry `json:"entries,omitempty"`
}

func NewRedisPinnedSeedSpec() *RedisPinnedSeedSpec {
	this := RedisPinnedSeedSpec{}
	var category string = "redis-pinned"
	this.Category = &category
	return &this
}

func NewRedisPinnedSeedSpecWithDefaults() *RedisPinnedSeedSpec {
	this := RedisPinnedSeedSpec{}
	var category string = "redis-pinned"
	this.Category = &category
	return &this
}

func (o *RedisPinnedSeedSpec) GetCategory() string {
	if o == nil || IsNil(o.Category) {
		var ret string
		return ret
	}
	return *o.Category
}

func (o *RedisPinnedSeedSpec) GetCategoryOk() (*string, bool) {
	if o == nil || IsNil(o.Category) {
		return nil, false
	}
	return o.Category, true
}

func (o *RedisPinnedSeedSpec) HasCategory() bool {
	if o != nil && !IsNil(o.Category) {
		return true
	}

	return false
}

func (o *RedisPinnedSeedSpec) SetCategory(v string) {
	o.Category = &v
}

func (o *RedisPinnedSeedSpec) GetEntries() []SeedEntry {
	if o == nil || IsNil(o.Entries) {
		var ret []SeedEntry
		return ret
	}
	return o.Entries
}

func (o *RedisPinnedSeedSpec) GetEntriesOk() ([]SeedEntry, bool) {
	if o == nil || IsNil(o.Entries) {
		return nil, false
	}
	return o.Entries, true
}

func (o *RedisPinnedSeedSpec) HasEntries() bool {
	if o != nil && !IsNil(o.Entries) {
		return true
	}

	return false
}

func (o *RedisPinnedSeedSpec) SetEntries(v []SeedEntry) {
	o.Entries = v
}

func (o RedisPinnedSeedSpec) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o RedisPinnedSeedSpec) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.Category) {
		toSerialize["category"] = o.Category
	}
	if !IsNil(o.Entries) {
		toSerialize["entries"] = o.Entries
	}
	return toSerialize, nil
}

type NullableRedisPinnedSeedSpec struct {
	value *RedisPinnedSeedSpec
	isSet bool
}

func (v NullableRedisPinnedSeedSpec) Get() *RedisPinnedSeedSpec {
	return v.value
}

func (v *NullableRedisPinnedSeedSpec) Set(val *RedisPinnedSeedSpec) {
	v.value = val
	v.isSet = true
}

func (v NullableRedisPinnedSeedSpec) IsSet() bool {
	return v.isSet
}

func (v *NullableRedisPinnedSeedSpec) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableRedisPinnedSeedSpec(val *RedisPinnedSeedSpec) *NullableRedisPinnedSeedSpec {
	return &NullableRedisPinnedSeedSpec{value: val, isSet: true}
}

func (v NullableRedisPinnedSeedSpec) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableRedisPinnedSeedSpec) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
