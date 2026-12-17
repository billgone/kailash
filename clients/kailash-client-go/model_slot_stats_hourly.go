package kailashclient

import (
	"encoding/json"
	"time"
)

var _ MappedNullable = &SlotStatsHourly{}

type SlotStatsHourly struct {
	AgentId         *string    `json:"agentId,omitempty"`
	Category        *string    `json:"category,omitempty"`
	DocCountLastSum *int64     `json:"docCountLastSum,omitempty"`
	DocCountMax     *int64     `json:"docCountMax,omitempty"`
	HourBucket      *time.Time `json:"hourBucket,omitempty"`
	Owner           *string    `json:"owner,omitempty"`
	SampleCount     *int64     `json:"sampleCount,omitempty"`
	SlotCount       *int64     `json:"slotCount,omitempty"`
	TenantId        *string    `json:"tenantId,omitempty"`
}

func NewSlotStatsHourly() *SlotStatsHourly {
	this := SlotStatsHourly{}
	return &this
}

func NewSlotStatsHourlyWithDefaults() *SlotStatsHourly {
	this := SlotStatsHourly{}
	return &this
}

func (o *SlotStatsHourly) GetAgentId() string {
	if o == nil || IsNil(o.AgentId) {
		var ret string
		return ret
	}
	return *o.AgentId
}

func (o *SlotStatsHourly) GetAgentIdOk() (*string, bool) {
	if o == nil || IsNil(o.AgentId) {
		return nil, false
	}
	return o.AgentId, true
}

func (o *SlotStatsHourly) HasAgentId() bool {
	if o != nil && !IsNil(o.AgentId) {
		return true
	}

	return false
}

func (o *SlotStatsHourly) SetAgentId(v string) {
	o.AgentId = &v
}

func (o *SlotStatsHourly) GetCategory() string {
	if o == nil || IsNil(o.Category) {
		var ret string
		return ret
	}
	return *o.Category
}

func (o *SlotStatsHourly) GetCategoryOk() (*string, bool) {
	if o == nil || IsNil(o.Category) {
		return nil, false
	}
	return o.Category, true
}

func (o *SlotStatsHourly) HasCategory() bool {
	if o != nil && !IsNil(o.Category) {
		return true
	}

	return false
}

func (o *SlotStatsHourly) SetCategory(v string) {
	o.Category = &v
}

func (o *SlotStatsHourly) GetDocCountLastSum() int64 {
	if o == nil || IsNil(o.DocCountLastSum) {
		var ret int64
		return ret
	}
	return *o.DocCountLastSum
}

func (o *SlotStatsHourly) GetDocCountLastSumOk() (*int64, bool) {
	if o == nil || IsNil(o.DocCountLastSum) {
		return nil, false
	}
	return o.DocCountLastSum, true
}

func (o *SlotStatsHourly) HasDocCountLastSum() bool {
	if o != nil && !IsNil(o.DocCountLastSum) {
		return true
	}

	return false
}

func (o *SlotStatsHourly) SetDocCountLastSum(v int64) {
	o.DocCountLastSum = &v
}

func (o *SlotStatsHourly) GetDocCountMax() int64 {
	if o == nil || IsNil(o.DocCountMax) {
		var ret int64
		return ret
	}
	return *o.DocCountMax
}

func (o *SlotStatsHourly) GetDocCountMaxOk() (*int64, bool) {
	if o == nil || IsNil(o.DocCountMax) {
		return nil, false
	}
	return o.DocCountMax, true
}

func (o *SlotStatsHourly) HasDocCountMax() bool {
	if o != nil && !IsNil(o.DocCountMax) {
		return true
	}

	return false
}

func (o *SlotStatsHourly) SetDocCountMax(v int64) {
	o.DocCountMax = &v
}

func (o *SlotStatsHourly) GetHourBucket() time.Time {
	if o == nil || IsNil(o.HourBucket) {
		var ret time.Time
		return ret
	}
	return *o.HourBucket
}

func (o *SlotStatsHourly) GetHourBucketOk() (*time.Time, bool) {
	if o == nil || IsNil(o.HourBucket) {
		return nil, false
	}
	return o.HourBucket, true
}

func (o *SlotStatsHourly) HasHourBucket() bool {
	if o != nil && !IsNil(o.HourBucket) {
		return true
	}

	return false
}

func (o *SlotStatsHourly) SetHourBucket(v time.Time) {
	o.HourBucket = &v
}

func (o *SlotStatsHourly) GetOwner() string {
	if o == nil || IsNil(o.Owner) {
		var ret string
		return ret
	}
	return *o.Owner
}

func (o *SlotStatsHourly) GetOwnerOk() (*string, bool) {
	if o == nil || IsNil(o.Owner) {
		return nil, false
	}
	return o.Owner, true
}

func (o *SlotStatsHourly) HasOwner() bool {
	if o != nil && !IsNil(o.Owner) {
		return true
	}

	return false
}

func (o *SlotStatsHourly) SetOwner(v string) {
	o.Owner = &v
}

func (o *SlotStatsHourly) GetSampleCount() int64 {
	if o == nil || IsNil(o.SampleCount) {
		var ret int64
		return ret
	}
	return *o.SampleCount
}

func (o *SlotStatsHourly) GetSampleCountOk() (*int64, bool) {
	if o == nil || IsNil(o.SampleCount) {
		return nil, false
	}
	return o.SampleCount, true
}

func (o *SlotStatsHourly) HasSampleCount() bool {
	if o != nil && !IsNil(o.SampleCount) {
		return true
	}

	return false
}

func (o *SlotStatsHourly) SetSampleCount(v int64) {
	o.SampleCount = &v
}

func (o *SlotStatsHourly) GetSlotCount() int64 {
	if o == nil || IsNil(o.SlotCount) {
		var ret int64
		return ret
	}
	return *o.SlotCount
}

func (o *SlotStatsHourly) GetSlotCountOk() (*int64, bool) {
	if o == nil || IsNil(o.SlotCount) {
		return nil, false
	}
	return o.SlotCount, true
}

func (o *SlotStatsHourly) HasSlotCount() bool {
	if o != nil && !IsNil(o.SlotCount) {
		return true
	}

	return false
}

func (o *SlotStatsHourly) SetSlotCount(v int64) {
	o.SlotCount = &v
}

func (o *SlotStatsHourly) GetTenantId() string {
	if o == nil || IsNil(o.TenantId) {
		var ret string
		return ret
	}
	return *o.TenantId
}

func (o *SlotStatsHourly) GetTenantIdOk() (*string, bool) {
	if o == nil || IsNil(o.TenantId) {
		return nil, false
	}
	return o.TenantId, true
}

func (o *SlotStatsHourly) HasTenantId() bool {
	if o != nil && !IsNil(o.TenantId) {
		return true
	}

	return false
}

func (o *SlotStatsHourly) SetTenantId(v string) {
	o.TenantId = &v
}

func (o SlotStatsHourly) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o SlotStatsHourly) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.AgentId) {
		toSerialize["agentId"] = o.AgentId
	}
	if !IsNil(o.Category) {
		toSerialize["category"] = o.Category
	}
	if !IsNil(o.DocCountLastSum) {
		toSerialize["docCountLastSum"] = o.DocCountLastSum
	}
	if !IsNil(o.DocCountMax) {
		toSerialize["docCountMax"] = o.DocCountMax
	}
	if !IsNil(o.HourBucket) {
		toSerialize["hourBucket"] = o.HourBucket
	}
	if !IsNil(o.Owner) {
		toSerialize["owner"] = o.Owner
	}
	if !IsNil(o.SampleCount) {
		toSerialize["sampleCount"] = o.SampleCount
	}
	if !IsNil(o.SlotCount) {
		toSerialize["slotCount"] = o.SlotCount
	}
	if !IsNil(o.TenantId) {
		toSerialize["tenantId"] = o.TenantId
	}
	return toSerialize, nil
}

type NullableSlotStatsHourly struct {
	value *SlotStatsHourly
	isSet bool
}

func (v NullableSlotStatsHourly) Get() *SlotStatsHourly {
	return v.value
}

func (v *NullableSlotStatsHourly) Set(val *SlotStatsHourly) {
	v.value = val
	v.isSet = true
}

func (v NullableSlotStatsHourly) IsSet() bool {
	return v.isSet
}

func (v *NullableSlotStatsHourly) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableSlotStatsHourly(val *SlotStatsHourly) *NullableSlotStatsHourly {
	return &NullableSlotStatsHourly{value: val, isSet: true}
}

func (v NullableSlotStatsHourly) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableSlotStatsHourly) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
