package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &ProvisionRequest{}

type ProvisionRequest struct {
	Spec *SeedSpec `json:"spec,omitempty"`
}

func NewProvisionRequest() *ProvisionRequest {
	this := ProvisionRequest{}
	return &this
}

func NewProvisionRequestWithDefaults() *ProvisionRequest {
	this := ProvisionRequest{}
	return &this
}

func (o *ProvisionRequest) GetSpec() SeedSpec {
	if o == nil || IsNil(o.Spec) {
		var ret SeedSpec
		return ret
	}
	return *o.Spec
}

func (o *ProvisionRequest) GetSpecOk() (*SeedSpec, bool) {
	if o == nil || IsNil(o.Spec) {
		return nil, false
	}
	return o.Spec, true
}

func (o *ProvisionRequest) HasSpec() bool {
	if o != nil && !IsNil(o.Spec) {
		return true
	}

	return false
}

func (o *ProvisionRequest) SetSpec(v SeedSpec) {
	o.Spec = &v
}

func (o ProvisionRequest) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o ProvisionRequest) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.Spec) {
		toSerialize["spec"] = o.Spec
	}
	return toSerialize, nil
}

type NullableProvisionRequest struct {
	value *ProvisionRequest
	isSet bool
}

func (v NullableProvisionRequest) Get() *ProvisionRequest {
	return v.value
}

func (v *NullableProvisionRequest) Set(val *ProvisionRequest) {
	v.value = val
	v.isSet = true
}

func (v NullableProvisionRequest) IsSet() bool {
	return v.isSet
}

func (v *NullableProvisionRequest) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableProvisionRequest(val *ProvisionRequest) *NullableProvisionRequest {
	return &NullableProvisionRequest{value: val, isSet: true}
}

func (v NullableProvisionRequest) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableProvisionRequest) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
