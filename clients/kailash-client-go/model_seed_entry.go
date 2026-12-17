package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &SeedEntry{}

type SeedEntry struct {
	Key        *string `json:"key,omitempty"`
	TtlSeconds *int64  `json:"ttlSeconds,omitempty"`
	Value      *string `json:"value,omitempty"`
}

func NewSeedEntry() *SeedEntry {
	this := SeedEntry{}
	return &this
}

func NewSeedEntryWithDefaults() *SeedEntry {
	this := SeedEntry{}
	return &this
}

func (o *SeedEntry) GetKey() string {
	if o == nil || IsNil(o.Key) {
		var ret string
		return ret
	}
	return *o.Key
}

func (o *SeedEntry) GetKeyOk() (*string, bool) {
	if o == nil || IsNil(o.Key) {
		return nil, false
	}
	return o.Key, true
}

func (o *SeedEntry) HasKey() bool {
	if o != nil && !IsNil(o.Key) {
		return true
	}

	return false
}

func (o *SeedEntry) SetKey(v string) {
	o.Key = &v
}

func (o *SeedEntry) GetTtlSeconds() int64 {
	if o == nil || IsNil(o.TtlSeconds) {
		var ret int64
		return ret
	}
	return *o.TtlSeconds
}

func (o *SeedEntry) GetTtlSecondsOk() (*int64, bool) {
	if o == nil || IsNil(o.TtlSeconds) {
		return nil, false
	}
	return o.TtlSeconds, true
}

func (o *SeedEntry) HasTtlSeconds() bool {
	if o != nil && !IsNil(o.TtlSeconds) {
		return true
	}

	return false
}

func (o *SeedEntry) SetTtlSeconds(v int64) {
	o.TtlSeconds = &v
}

func (o *SeedEntry) GetValue() string {
	if o == nil || IsNil(o.Value) {
		var ret string
		return ret
	}
	return *o.Value
}

func (o *SeedEntry) GetValueOk() (*string, bool) {
	if o == nil || IsNil(o.Value) {
		return nil, false
	}
	return o.Value, true
}

func (o *SeedEntry) HasValue() bool {
	if o != nil && !IsNil(o.Value) {
		return true
	}

	return false
}

func (o *SeedEntry) SetValue(v string) {
	o.Value = &v
}

func (o SeedEntry) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o SeedEntry) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.Key) {
		toSerialize["key"] = o.Key
	}
	if !IsNil(o.TtlSeconds) {
		toSerialize["ttlSeconds"] = o.TtlSeconds
	}
	if !IsNil(o.Value) {
		toSerialize["value"] = o.Value
	}
	return toSerialize, nil
}

type NullableSeedEntry struct {
	value *SeedEntry
	isSet bool
}

func (v NullableSeedEntry) Get() *SeedEntry {
	return v.value
}

func (v *NullableSeedEntry) Set(val *SeedEntry) {
	v.value = val
	v.isSet = true
}

func (v NullableSeedEntry) IsSet() bool {
	return v.isSet
}

func (v *NullableSeedEntry) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableSeedEntry(val *SeedEntry) *NullableSeedEntry {
	return &NullableSeedEntry{value: val, isSet: true}
}

func (v NullableSeedEntry) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableSeedEntry) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
