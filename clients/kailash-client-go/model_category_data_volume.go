package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &CategoryDataVolume{}

type CategoryDataVolume struct {
	Category        *string `json:"category,omitempty"`
	DocCountLastSum *int64  `json:"docCountLastSum,omitempty"`
}

func NewCategoryDataVolume() *CategoryDataVolume {
	this := CategoryDataVolume{}
	return &this
}

func NewCategoryDataVolumeWithDefaults() *CategoryDataVolume {
	this := CategoryDataVolume{}
	return &this
}

func (o *CategoryDataVolume) GetCategory() string {
	if o == nil || IsNil(o.Category) {
		var ret string
		return ret
	}
	return *o.Category
}

func (o *CategoryDataVolume) GetCategoryOk() (*string, bool) {
	if o == nil || IsNil(o.Category) {
		return nil, false
	}
	return o.Category, true
}

func (o *CategoryDataVolume) HasCategory() bool {
	if o != nil && !IsNil(o.Category) {
		return true
	}

	return false
}

func (o *CategoryDataVolume) SetCategory(v string) {
	o.Category = &v
}

func (o *CategoryDataVolume) GetDocCountLastSum() int64 {
	if o == nil || IsNil(o.DocCountLastSum) {
		var ret int64
		return ret
	}
	return *o.DocCountLastSum
}

func (o *CategoryDataVolume) GetDocCountLastSumOk() (*int64, bool) {
	if o == nil || IsNil(o.DocCountLastSum) {
		return nil, false
	}
	return o.DocCountLastSum, true
}

func (o *CategoryDataVolume) HasDocCountLastSum() bool {
	if o != nil && !IsNil(o.DocCountLastSum) {
		return true
	}

	return false
}

func (o *CategoryDataVolume) SetDocCountLastSum(v int64) {
	o.DocCountLastSum = &v
}

func (o CategoryDataVolume) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o CategoryDataVolume) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.Category) {
		toSerialize["category"] = o.Category
	}
	if !IsNil(o.DocCountLastSum) {
		toSerialize["docCountLastSum"] = o.DocCountLastSum
	}
	return toSerialize, nil
}

type NullableCategoryDataVolume struct {
	value *CategoryDataVolume
	isSet bool
}

func (v NullableCategoryDataVolume) Get() *CategoryDataVolume {
	return v.value
}

func (v *NullableCategoryDataVolume) Set(val *CategoryDataVolume) {
	v.value = val
	v.isSet = true
}

func (v NullableCategoryDataVolume) IsSet() bool {
	return v.isSet
}

func (v *NullableCategoryDataVolume) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableCategoryDataVolume(val *CategoryDataVolume) *NullableCategoryDataVolume {
	return &NullableCategoryDataVolume{value: val, isSet: true}
}

func (v NullableCategoryDataVolume) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableCategoryDataVolume) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
