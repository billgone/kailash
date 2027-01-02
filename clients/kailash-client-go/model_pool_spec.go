package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &PoolSpec{}

type PoolSpec struct {
	Empty *bool `json:"empty,omitempty"`

	Initialized *bool `json:"initialized,omitempty"`
}

func NewPoolSpec() *PoolSpec {
	this := PoolSpec{}
	return &this
}

func NewPoolSpecWithDefaults() *PoolSpec {
	this := PoolSpec{}
	return &this
}

func (o *PoolSpec) GetEmpty() bool {
	if o == nil || IsNil(o.Empty) {
		var ret bool
		return ret
	}
	return *o.Empty
}

func (o *PoolSpec) GetEmptyOk() (*bool, bool) {
	if o == nil || IsNil(o.Empty) {
		return nil, false
	}
	return o.Empty, true
}

func (o *PoolSpec) HasEmpty() bool {
	if o != nil && !IsNil(o.Empty) {
		return true
	}

	return false
}

func (o *PoolSpec) SetEmpty(v bool) {
	o.Empty = &v
}

func (o *PoolSpec) GetInitialized() bool {
	if o == nil || IsNil(o.Initialized) {
		var ret bool
		return ret
	}
	return *o.Initialized
}

func (o *PoolSpec) GetInitializedOk() (*bool, bool) {
	if o == nil || IsNil(o.Initialized) {
		return nil, false
	}
	return o.Initialized, true
}

func (o *PoolSpec) HasInitialized() bool {
	if o != nil && !IsNil(o.Initialized) {
		return true
	}

	return false
}

func (o *PoolSpec) SetInitialized(v bool) {
	o.Initialized = &v
}

func (o PoolSpec) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o PoolSpec) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.Empty) {
		toSerialize["empty"] = o.Empty
	}
	if !IsNil(o.Initialized) {
		toSerialize["initialized"] = o.Initialized
	}
	return toSerialize, nil
}

type NullablePoolSpec struct {
	value *PoolSpec
	isSet bool
}

func (v NullablePoolSpec) Get() *PoolSpec {
	return v.value
}

func (v *NullablePoolSpec) Set(val *PoolSpec) {
	v.value = val
	v.isSet = true
}

func (v NullablePoolSpec) IsSet() bool {
	return v.isSet
}

func (v *NullablePoolSpec) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullablePoolSpec(val *PoolSpec) *NullablePoolSpec {
	return &NullablePoolSpec{value: val, isSet: true}
}

func (v NullablePoolSpec) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullablePoolSpec) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
