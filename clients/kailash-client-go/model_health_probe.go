package kailashclient

import (
	"encoding/json"
	"time"
)

var _ MappedNullable = &HealthProbe{}

type HealthProbe struct {
	HealthDetail *string    `json:"healthDetail,omitempty"`
	ProbedAt     *time.Time `json:"probedAt,omitempty"`
	SlotId       *string    `json:"slotId,omitempty"`
	Status       *string    `json:"status,omitempty"`
}

func NewHealthProbe() *HealthProbe {
	this := HealthProbe{}
	return &this
}

func NewHealthProbeWithDefaults() *HealthProbe {
	this := HealthProbe{}
	return &this
}

func (o *HealthProbe) GetHealthDetail() string {
	if o == nil || IsNil(o.HealthDetail) {
		var ret string
		return ret
	}
	return *o.HealthDetail
}

func (o *HealthProbe) GetHealthDetailOk() (*string, bool) {
	if o == nil || IsNil(o.HealthDetail) {
		return nil, false
	}
	return o.HealthDetail, true
}

func (o *HealthProbe) HasHealthDetail() bool {
	if o != nil && !IsNil(o.HealthDetail) {
		return true
	}

	return false
}

func (o *HealthProbe) SetHealthDetail(v string) {
	o.HealthDetail = &v
}

func (o *HealthProbe) GetProbedAt() time.Time {
	if o == nil || IsNil(o.ProbedAt) {
		var ret time.Time
		return ret
	}
	return *o.ProbedAt
}

func (o *HealthProbe) GetProbedAtOk() (*time.Time, bool) {
	if o == nil || IsNil(o.ProbedAt) {
		return nil, false
	}
	return o.ProbedAt, true
}

func (o *HealthProbe) HasProbedAt() bool {
	if o != nil && !IsNil(o.ProbedAt) {
		return true
	}

	return false
}

func (o *HealthProbe) SetProbedAt(v time.Time) {
	o.ProbedAt = &v
}

func (o *HealthProbe) GetSlotId() string {
	if o == nil || IsNil(o.SlotId) {
		var ret string
		return ret
	}
	return *o.SlotId
}

func (o *HealthProbe) GetSlotIdOk() (*string, bool) {
	if o == nil || IsNil(o.SlotId) {
		return nil, false
	}
	return o.SlotId, true
}

func (o *HealthProbe) HasSlotId() bool {
	if o != nil && !IsNil(o.SlotId) {
		return true
	}

	return false
}

func (o *HealthProbe) SetSlotId(v string) {
	o.SlotId = &v
}

func (o *HealthProbe) GetStatus() string {
	if o == nil || IsNil(o.Status) {
		var ret string
		return ret
	}
	return *o.Status
}

func (o *HealthProbe) GetStatusOk() (*string, bool) {
	if o == nil || IsNil(o.Status) {
		return nil, false
	}
	return o.Status, true
}

func (o *HealthProbe) HasStatus() bool {
	if o != nil && !IsNil(o.Status) {
		return true
	}

	return false
}

func (o *HealthProbe) SetStatus(v string) {
	o.Status = &v
}

func (o HealthProbe) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o HealthProbe) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.HealthDetail) {
		toSerialize["healthDetail"] = o.HealthDetail
	}
	if !IsNil(o.ProbedAt) {
		toSerialize["probedAt"] = o.ProbedAt
	}
	if !IsNil(o.SlotId) {
		toSerialize["slotId"] = o.SlotId
	}
	if !IsNil(o.Status) {
		toSerialize["status"] = o.Status
	}
	return toSerialize, nil
}

type NullableHealthProbe struct {
	value *HealthProbe
	isSet bool
}

func (v NullableHealthProbe) Get() *HealthProbe {
	return v.value
}

func (v *NullableHealthProbe) Set(val *HealthProbe) {
	v.value = val
	v.isSet = true
}

func (v NullableHealthProbe) IsSet() bool {
	return v.isSet
}

func (v *NullableHealthProbe) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableHealthProbe(val *HealthProbe) *NullableHealthProbe {
	return &NullableHealthProbe{value: val, isSet: true}
}

func (v NullableHealthProbe) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableHealthProbe) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
