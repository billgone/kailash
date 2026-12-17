package kailashclient

import (
	"encoding/json"
	"time"
)

var _ MappedNullable = &LatestHour{}

type LatestHour struct {
	Categories []CategoryDataVolume `json:"categories,omitempty"`
	HourBucket *time.Time           `json:"hourBucket,omitempty"`
}

func NewLatestHour() *LatestHour {
	this := LatestHour{}
	return &this
}

func NewLatestHourWithDefaults() *LatestHour {
	this := LatestHour{}
	return &this
}

func (o *LatestHour) GetCategories() []CategoryDataVolume {
	if o == nil || IsNil(o.Categories) {
		var ret []CategoryDataVolume
		return ret
	}
	return o.Categories
}

func (o *LatestHour) GetCategoriesOk() ([]CategoryDataVolume, bool) {
	if o == nil || IsNil(o.Categories) {
		return nil, false
	}
	return o.Categories, true
}

func (o *LatestHour) HasCategories() bool {
	if o != nil && !IsNil(o.Categories) {
		return true
	}

	return false
}

func (o *LatestHour) SetCategories(v []CategoryDataVolume) {
	o.Categories = v
}

func (o *LatestHour) GetHourBucket() time.Time {
	if o == nil || IsNil(o.HourBucket) {
		var ret time.Time
		return ret
	}
	return *o.HourBucket
}

func (o *LatestHour) GetHourBucketOk() (*time.Time, bool) {
	if o == nil || IsNil(o.HourBucket) {
		return nil, false
	}
	return o.HourBucket, true
}

func (o *LatestHour) HasHourBucket() bool {
	if o != nil && !IsNil(o.HourBucket) {
		return true
	}

	return false
}

func (o *LatestHour) SetHourBucket(v time.Time) {
	o.HourBucket = &v
}

func (o LatestHour) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o LatestHour) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.Categories) {
		toSerialize["categories"] = o.Categories
	}
	if !IsNil(o.HourBucket) {
		toSerialize["hourBucket"] = o.HourBucket
	}
	return toSerialize, nil
}

type NullableLatestHour struct {
	value *LatestHour
	isSet bool
}

func (v NullableLatestHour) Get() *LatestHour {
	return v.value
}

func (v *NullableLatestHour) Set(val *LatestHour) {
	v.value = val
	v.isSet = true
}

func (v NullableLatestHour) IsSet() bool {
	return v.isSet
}

func (v *NullableLatestHour) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableLatestHour(val *LatestHour) *NullableLatestHour {
	return &NullableLatestHour{value: val, isSet: true}
}

func (v NullableLatestHour) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableLatestHour) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
