package kailashclient

import (
	"bytes"
	"encoding/json"
	"fmt"
)

var _ MappedNullable = &AcquireRequest{}

type AcquireRequest struct {
	ClientId       *string  `json:"clientId,omitempty" validate:"regexp=[\\\\x20-\\\\x7E]*"`
	IdempotencyKey *string  `json:"idempotencyKey,omitempty" validate:"regexp=[\\\\x20-\\\\x7E]*"`
	SnapshotId     *string  `json:"snapshotId,omitempty"`
	Spec           SlotSpec `json:"spec"`
	WhenFull       *string  `json:"whenFull,omitempty"`
}

type _AcquireRequest AcquireRequest

func NewAcquireRequest(spec SlotSpec) *AcquireRequest {
	this := AcquireRequest{}
	this.Spec = spec
	return &this
}

func NewAcquireRequestWithDefaults() *AcquireRequest {
	this := AcquireRequest{}
	return &this
}

func (o *AcquireRequest) GetClientId() string {
	if o == nil || IsNil(o.ClientId) {
		var ret string
		return ret
	}
	return *o.ClientId
}

func (o *AcquireRequest) GetClientIdOk() (*string, bool) {
	if o == nil || IsNil(o.ClientId) {
		return nil, false
	}
	return o.ClientId, true
}

func (o *AcquireRequest) HasClientId() bool {
	if o != nil && !IsNil(o.ClientId) {
		return true
	}

	return false
}

func (o *AcquireRequest) SetClientId(v string) {
	o.ClientId = &v
}

func (o *AcquireRequest) GetIdempotencyKey() string {
	if o == nil || IsNil(o.IdempotencyKey) {
		var ret string
		return ret
	}
	return *o.IdempotencyKey
}

func (o *AcquireRequest) GetIdempotencyKeyOk() (*string, bool) {
	if o == nil || IsNil(o.IdempotencyKey) {
		return nil, false
	}
	return o.IdempotencyKey, true
}

func (o *AcquireRequest) HasIdempotencyKey() bool {
	if o != nil && !IsNil(o.IdempotencyKey) {
		return true
	}

	return false
}

func (o *AcquireRequest) SetIdempotencyKey(v string) {
	o.IdempotencyKey = &v
}

func (o *AcquireRequest) GetSnapshotId() string {
	if o == nil || IsNil(o.SnapshotId) {
		var ret string
		return ret
	}
	return *o.SnapshotId
}

func (o *AcquireRequest) GetSnapshotIdOk() (*string, bool) {
	if o == nil || IsNil(o.SnapshotId) {
		return nil, false
	}
	return o.SnapshotId, true
}

func (o *AcquireRequest) HasSnapshotId() bool {
	if o != nil && !IsNil(o.SnapshotId) {
		return true
	}

	return false
}

func (o *AcquireRequest) SetSnapshotId(v string) {
	o.SnapshotId = &v
}

func (o *AcquireRequest) GetSpec() SlotSpec {
	if o == nil {
		var ret SlotSpec
		return ret
	}

	return o.Spec
}

func (o *AcquireRequest) GetSpecOk() (*SlotSpec, bool) {
	if o == nil {
		return nil, false
	}
	return &o.Spec, true
}

func (o *AcquireRequest) SetSpec(v SlotSpec) {
	o.Spec = v
}

func (o *AcquireRequest) GetWhenFull() string {
	if o == nil || IsNil(o.WhenFull) {
		var ret string
		return ret
	}
	return *o.WhenFull
}

func (o *AcquireRequest) GetWhenFullOk() (*string, bool) {
	if o == nil || IsNil(o.WhenFull) {
		return nil, false
	}
	return o.WhenFull, true
}

func (o *AcquireRequest) HasWhenFull() bool {
	if o != nil && !IsNil(o.WhenFull) {
		return true
	}

	return false
}

func (o *AcquireRequest) SetWhenFull(v string) {
	o.WhenFull = &v
}

func (o AcquireRequest) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o AcquireRequest) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.ClientId) {
		toSerialize["clientId"] = o.ClientId
	}
	if !IsNil(o.IdempotencyKey) {
		toSerialize["idempotencyKey"] = o.IdempotencyKey
	}
	if !IsNil(o.SnapshotId) {
		toSerialize["snapshotId"] = o.SnapshotId
	}
	toSerialize["spec"] = o.Spec
	if !IsNil(o.WhenFull) {
		toSerialize["whenFull"] = o.WhenFull
	}
	return toSerialize, nil
}

func (o *AcquireRequest) UnmarshalJSON(data []byte) (err error) {
	requiredProperties := []string{
		"spec",
	}

	allProperties := make(map[string]interface{})

	err = json.Unmarshal(data, &allProperties)

	if err != nil {
		return err
	}

	for _, requiredProperty := range requiredProperties {
		if _, exists := allProperties[requiredProperty]; !exists {
			return fmt.Errorf("no value given for required property %v", requiredProperty)
		}
	}

	varAcquireRequest := _AcquireRequest{}

	decoder := json.NewDecoder(bytes.NewReader(data))
	decoder.DisallowUnknownFields()
	err = decoder.Decode(&varAcquireRequest)

	if err != nil {
		return err
	}

	*o = AcquireRequest(varAcquireRequest)

	return err
}

type NullableAcquireRequest struct {
	value *AcquireRequest
	isSet bool
}

func (v NullableAcquireRequest) Get() *AcquireRequest {
	return v.value
}

func (v *NullableAcquireRequest) Set(val *AcquireRequest) {
	v.value = val
	v.isSet = true
}

func (v NullableAcquireRequest) IsSet() bool {
	return v.isSet
}

func (v *NullableAcquireRequest) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableAcquireRequest(val *AcquireRequest) *NullableAcquireRequest {
	return &NullableAcquireRequest{value: val, isSet: true}
}

func (v NullableAcquireRequest) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableAcquireRequest) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
