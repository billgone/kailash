package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &EsSeedSpec{}

type EsSeedSpec struct {
	Category *string `json:"category,omitempty"`

	SeedDocs []map[string]map[string]interface{} `json:"seedDocs,omitempty"`
}

func NewEsSeedSpec() *EsSeedSpec {
	this := EsSeedSpec{}
	var category string = "elasticsearch"
	this.Category = &category
	return &this
}

func NewEsSeedSpecWithDefaults() *EsSeedSpec {
	this := EsSeedSpec{}
	var category string = "elasticsearch"
	this.Category = &category
	return &this
}

func (o *EsSeedSpec) GetCategory() string {
	if o == nil || IsNil(o.Category) {
		var ret string
		return ret
	}
	return *o.Category
}

func (o *EsSeedSpec) GetCategoryOk() (*string, bool) {
	if o == nil || IsNil(o.Category) {
		return nil, false
	}
	return o.Category, true
}

func (o *EsSeedSpec) HasCategory() bool {
	if o != nil && !IsNil(o.Category) {
		return true
	}

	return false
}

func (o *EsSeedSpec) SetCategory(v string) {
	o.Category = &v
}

func (o *EsSeedSpec) GetSeedDocs() []map[string]map[string]interface{} {
	if o == nil || IsNil(o.SeedDocs) {
		var ret []map[string]map[string]interface{}
		return ret
	}
	return o.SeedDocs
}

func (o *EsSeedSpec) GetSeedDocsOk() ([]map[string]map[string]interface{}, bool) {
	if o == nil || IsNil(o.SeedDocs) {
		return nil, false
	}
	return o.SeedDocs, true
}

func (o *EsSeedSpec) HasSeedDocs() bool {
	if o != nil && !IsNil(o.SeedDocs) {
		return true
	}

	return false
}

func (o *EsSeedSpec) SetSeedDocs(v []map[string]map[string]interface{}) {
	o.SeedDocs = v
}

func (o EsSeedSpec) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o EsSeedSpec) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.Category) {
		toSerialize["category"] = o.Category
	}
	if !IsNil(o.SeedDocs) {
		toSerialize["seedDocs"] = o.SeedDocs
	}
	return toSerialize, nil
}

type NullableEsSeedSpec struct {
	value *EsSeedSpec
	isSet bool
}

func (v NullableEsSeedSpec) Get() *EsSeedSpec {
	return v.value
}

func (v *NullableEsSeedSpec) Set(val *EsSeedSpec) {
	v.value = val
	v.isSet = true
}

func (v NullableEsSeedSpec) IsSet() bool {
	return v.isSet
}

func (v *NullableEsSeedSpec) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableEsSeedSpec(val *EsSeedSpec) *NullableEsSeedSpec {
	return &NullableEsSeedSpec{value: val, isSet: true}
}

func (v NullableEsSeedSpec) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableEsSeedSpec) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
