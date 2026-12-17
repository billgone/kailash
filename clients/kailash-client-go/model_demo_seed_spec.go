package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &DemoSeedSpec{}

type DemoSeedSpec struct {
	Category *string `json:"category,omitempty"`

	Entries []string `json:"entries,omitempty"`
}

func NewDemoSeedSpec() *DemoSeedSpec {
	this := DemoSeedSpec{}
	var category string = "demo"
	this.Category = &category
	return &this
}

func NewDemoSeedSpecWithDefaults() *DemoSeedSpec {
	this := DemoSeedSpec{}
	var category string = "demo"
	this.Category = &category
	return &this
}

func (o *DemoSeedSpec) GetCategory() string {
	if o == nil || IsNil(o.Category) {
		var ret string
		return ret
	}
	return *o.Category
}

func (o *DemoSeedSpec) GetCategoryOk() (*string, bool) {
	if o == nil || IsNil(o.Category) {
		return nil, false
	}
	return o.Category, true
}

func (o *DemoSeedSpec) HasCategory() bool {
	if o != nil && !IsNil(o.Category) {
		return true
	}

	return false
}

func (o *DemoSeedSpec) SetCategory(v string) {
	o.Category = &v
}

func (o *DemoSeedSpec) GetEntries() []string {
	if o == nil || IsNil(o.Entries) {
		var ret []string
		return ret
	}
	return o.Entries
}

func (o *DemoSeedSpec) GetEntriesOk() ([]string, bool) {
	if o == nil || IsNil(o.Entries) {
		return nil, false
	}
	return o.Entries, true
}

func (o *DemoSeedSpec) HasEntries() bool {
	if o != nil && !IsNil(o.Entries) {
		return true
	}

	return false
}

func (o *DemoSeedSpec) SetEntries(v []string) {
	o.Entries = v
}

func (o DemoSeedSpec) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o DemoSeedSpec) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.Category) {
		toSerialize["category"] = o.Category
	}
	if !IsNil(o.Entries) {
		toSerialize["entries"] = o.Entries
	}
	return toSerialize, nil
}

type NullableDemoSeedSpec struct {
	value *DemoSeedSpec
	isSet bool
}

func (v NullableDemoSeedSpec) Get() *DemoSeedSpec {
	return v.value
}

func (v *NullableDemoSeedSpec) Set(val *DemoSeedSpec) {
	v.value = val
	v.isSet = true
}

func (v NullableDemoSeedSpec) IsSet() bool {
	return v.isSet
}

func (v *NullableDemoSeedSpec) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableDemoSeedSpec(val *DemoSeedSpec) *NullableDemoSeedSpec {
	return &NullableDemoSeedSpec{value: val, isSet: true}
}

func (v NullableDemoSeedSpec) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableDemoSeedSpec) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
