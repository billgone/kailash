package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &StatsProbe{}

type StatsProbe struct {
	DocCount  *int64                 `json:"docCount,omitempty"`
	Extra     map[string]interface{} `json:"extra,omitempty"`
	SizeBytes *string                `json:"sizeBytes,omitempty"`
	SlotId    *string                `json:"slotId,omitempty"`
}

func NewStatsProbe() *StatsProbe {
	this := StatsProbe{}
	return &this
}

func NewStatsProbeWithDefaults() *StatsProbe {
	this := StatsProbe{}
	return &this
}

func (o *StatsProbe) GetDocCount() int64 {
	if o == nil || IsNil(o.DocCount) {
		var ret int64
		return ret
	}
	return *o.DocCount
}

func (o *StatsProbe) GetDocCountOk() (*int64, bool) {
	if o == nil || IsNil(o.DocCount) {
		return nil, false
	}
	return o.DocCount, true
}

func (o *StatsProbe) HasDocCount() bool {
	if o != nil && !IsNil(o.DocCount) {
		return true
	}

	return false
}

func (o *StatsProbe) SetDocCount(v int64) {
	o.DocCount = &v
}

func (o *StatsProbe) GetExtra() map[string]interface{} {
	if o == nil || IsNil(o.Extra) {
		var ret map[string]interface{}
		return ret
	}
	return o.Extra
}

func (o *StatsProbe) GetExtraOk() (map[string]interface{}, bool) {
	if o == nil || IsNil(o.Extra) {
		return map[string]interface{}{}, false
	}
	return o.Extra, true
}

func (o *StatsProbe) HasExtra() bool {
	if o != nil && !IsNil(o.Extra) {
		return true
	}

	return false
}

func (o *StatsProbe) SetExtra(v map[string]interface{}) {
	o.Extra = v
}

func (o *StatsProbe) GetSizeBytes() string {
	if o == nil || IsNil(o.SizeBytes) {
		var ret string
		return ret
	}
	return *o.SizeBytes
}

func (o *StatsProbe) GetSizeBytesOk() (*string, bool) {
	if o == nil || IsNil(o.SizeBytes) {
		return nil, false
	}
	return o.SizeBytes, true
}

func (o *StatsProbe) HasSizeBytes() bool {
	if o != nil && !IsNil(o.SizeBytes) {
		return true
	}

	return false
}

func (o *StatsProbe) SetSizeBytes(v string) {
	o.SizeBytes = &v
}

func (o *StatsProbe) GetSlotId() string {
	if o == nil || IsNil(o.SlotId) {
		var ret string
		return ret
	}
	return *o.SlotId
}

func (o *StatsProbe) GetSlotIdOk() (*string, bool) {
	if o == nil || IsNil(o.SlotId) {
		return nil, false
	}
	return o.SlotId, true
}

func (o *StatsProbe) HasSlotId() bool {
	if o != nil && !IsNil(o.SlotId) {
		return true
	}

	return false
}

func (o *StatsProbe) SetSlotId(v string) {
	o.SlotId = &v
}

func (o StatsProbe) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o StatsProbe) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.DocCount) {
		toSerialize["docCount"] = o.DocCount
	}
	if !IsNil(o.Extra) {
		toSerialize["extra"] = o.Extra
	}
	if !IsNil(o.SizeBytes) {
		toSerialize["sizeBytes"] = o.SizeBytes
	}
	if !IsNil(o.SlotId) {
		toSerialize["slotId"] = o.SlotId
	}
	return toSerialize, nil
}

type NullableStatsProbe struct {
	value *StatsProbe
	isSet bool
}

func (v NullableStatsProbe) Get() *StatsProbe {
	return v.value
}

func (v *NullableStatsProbe) Set(val *StatsProbe) {
	v.value = val
	v.isSet = true
}

func (v NullableStatsProbe) IsSet() bool {
	return v.isSet
}

func (v *NullableStatsProbe) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableStatsProbe(val *StatsProbe) *NullableStatsProbe {
	return &NullableStatsProbe{value: val, isSet: true}
}

func (v NullableStatsProbe) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableStatsProbe) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
