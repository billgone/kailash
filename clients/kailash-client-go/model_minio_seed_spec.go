package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &MinioSeedSpec{}

type MinioSeedSpec struct {
	Category *string `json:"category,omitempty"`

	Entries []Entry `json:"entries,omitempty"`
}

func NewMinioSeedSpec() *MinioSeedSpec {
	this := MinioSeedSpec{}
	var category string = "minio"
	this.Category = &category
	return &this
}

func NewMinioSeedSpecWithDefaults() *MinioSeedSpec {
	this := MinioSeedSpec{}
	var category string = "minio"
	this.Category = &category
	return &this
}

func (o *MinioSeedSpec) GetCategory() string {
	if o == nil || IsNil(o.Category) {
		var ret string
		return ret
	}
	return *o.Category
}

func (o *MinioSeedSpec) GetCategoryOk() (*string, bool) {
	if o == nil || IsNil(o.Category) {
		return nil, false
	}
	return o.Category, true
}

func (o *MinioSeedSpec) HasCategory() bool {
	if o != nil && !IsNil(o.Category) {
		return true
	}

	return false
}

func (o *MinioSeedSpec) SetCategory(v string) {
	o.Category = &v
}

func (o *MinioSeedSpec) GetEntries() []Entry {
	if o == nil || IsNil(o.Entries) {
		var ret []Entry
		return ret
	}
	return o.Entries
}

func (o *MinioSeedSpec) GetEntriesOk() ([]Entry, bool) {
	if o == nil || IsNil(o.Entries) {
		return nil, false
	}
	return o.Entries, true
}

func (o *MinioSeedSpec) HasEntries() bool {
	if o != nil && !IsNil(o.Entries) {
		return true
	}

	return false
}

func (o *MinioSeedSpec) SetEntries(v []Entry) {
	o.Entries = v
}

func (o MinioSeedSpec) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o MinioSeedSpec) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.Category) {
		toSerialize["category"] = o.Category
	}
	if !IsNil(o.Entries) {
		toSerialize["entries"] = o.Entries
	}
	return toSerialize, nil
}

type NullableMinioSeedSpec struct {
	value *MinioSeedSpec
	isSet bool
}

func (v NullableMinioSeedSpec) Get() *MinioSeedSpec {
	return v.value
}

func (v *NullableMinioSeedSpec) Set(val *MinioSeedSpec) {
	v.value = val
	v.isSet = true
}

func (v NullableMinioSeedSpec) IsSet() bool {
	return v.isSet
}

func (v *NullableMinioSeedSpec) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableMinioSeedSpec(val *MinioSeedSpec) *NullableMinioSeedSpec {
	return &NullableMinioSeedSpec{value: val, isSet: true}
}

func (v NullableMinioSeedSpec) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableMinioSeedSpec) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
