package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &SnapshotCreateRequest{}

type SnapshotCreateRequest struct {
	AutoDeleteOnRelease *bool `json:"autoDeleteOnRelease,omitempty"`
}

func NewSnapshotCreateRequest() *SnapshotCreateRequest {
	this := SnapshotCreateRequest{}
	return &this
}

func NewSnapshotCreateRequestWithDefaults() *SnapshotCreateRequest {
	this := SnapshotCreateRequest{}
	return &this
}

func (o *SnapshotCreateRequest) GetAutoDeleteOnRelease() bool {
	if o == nil || IsNil(o.AutoDeleteOnRelease) {
		var ret bool
		return ret
	}
	return *o.AutoDeleteOnRelease
}

func (o *SnapshotCreateRequest) GetAutoDeleteOnReleaseOk() (*bool, bool) {
	if o == nil || IsNil(o.AutoDeleteOnRelease) {
		return nil, false
	}
	return o.AutoDeleteOnRelease, true
}

func (o *SnapshotCreateRequest) HasAutoDeleteOnRelease() bool {
	if o != nil && !IsNil(o.AutoDeleteOnRelease) {
		return true
	}

	return false
}

func (o *SnapshotCreateRequest) SetAutoDeleteOnRelease(v bool) {
	o.AutoDeleteOnRelease = &v
}

func (o SnapshotCreateRequest) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o SnapshotCreateRequest) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.AutoDeleteOnRelease) {
		toSerialize["autoDeleteOnRelease"] = o.AutoDeleteOnRelease
	}
	return toSerialize, nil
}

type NullableSnapshotCreateRequest struct {
	value *SnapshotCreateRequest
	isSet bool
}

func (v NullableSnapshotCreateRequest) Get() *SnapshotCreateRequest {
	return v.value
}

func (v *NullableSnapshotCreateRequest) Set(val *SnapshotCreateRequest) {
	v.value = val
	v.isSet = true
}

func (v NullableSnapshotCreateRequest) IsSet() bool {
	return v.isSet
}

func (v *NullableSnapshotCreateRequest) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableSnapshotCreateRequest(val *SnapshotCreateRequest) *NullableSnapshotCreateRequest {
	return &NullableSnapshotCreateRequest{value: val, isSet: true}
}

func (v NullableSnapshotCreateRequest) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableSnapshotCreateRequest) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
