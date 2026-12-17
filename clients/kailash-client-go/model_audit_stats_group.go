package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &AuditStatsGroup{}

type AuditStatsGroup struct {
	AcquireCount        *int64             `json:"acquireCount,omitempty"`
	AcquireFailureCount *int64             `json:"acquireFailureCount,omitempty"`
	AvgLifetimeMs       *int64             `json:"avgLifetimeMs,omitempty"`
	Buckets             []AuditStatsBucket `json:"buckets,omitempty"`
	Key                 *string            `json:"key,omitempty"`
	MaxLifetimeMs       *int64             `json:"maxLifetimeMs,omitempty"`
	ReleaseCount        *int64             `json:"releaseCount,omitempty"`
	TotalLifetimeMs     *int64             `json:"totalLifetimeMs,omitempty"`
}

func NewAuditStatsGroup() *AuditStatsGroup {
	this := AuditStatsGroup{}
	return &this
}

func NewAuditStatsGroupWithDefaults() *AuditStatsGroup {
	this := AuditStatsGroup{}
	return &this
}

func (o *AuditStatsGroup) GetAcquireCount() int64 {
	if o == nil || IsNil(o.AcquireCount) {
		var ret int64
		return ret
	}
	return *o.AcquireCount
}

func (o *AuditStatsGroup) GetAcquireCountOk() (*int64, bool) {
	if o == nil || IsNil(o.AcquireCount) {
		return nil, false
	}
	return o.AcquireCount, true
}

func (o *AuditStatsGroup) HasAcquireCount() bool {
	if o != nil && !IsNil(o.AcquireCount) {
		return true
	}

	return false
}

func (o *AuditStatsGroup) SetAcquireCount(v int64) {
	o.AcquireCount = &v
}

func (o *AuditStatsGroup) GetAcquireFailureCount() int64 {
	if o == nil || IsNil(o.AcquireFailureCount) {
		var ret int64
		return ret
	}
	return *o.AcquireFailureCount
}

func (o *AuditStatsGroup) GetAcquireFailureCountOk() (*int64, bool) {
	if o == nil || IsNil(o.AcquireFailureCount) {
		return nil, false
	}
	return o.AcquireFailureCount, true
}

func (o *AuditStatsGroup) HasAcquireFailureCount() bool {
	if o != nil && !IsNil(o.AcquireFailureCount) {
		return true
	}

	return false
}

func (o *AuditStatsGroup) SetAcquireFailureCount(v int64) {
	o.AcquireFailureCount = &v
}

func (o *AuditStatsGroup) GetAvgLifetimeMs() int64 {
	if o == nil || IsNil(o.AvgLifetimeMs) {
		var ret int64
		return ret
	}
	return *o.AvgLifetimeMs
}

func (o *AuditStatsGroup) GetAvgLifetimeMsOk() (*int64, bool) {
	if o == nil || IsNil(o.AvgLifetimeMs) {
		return nil, false
	}
	return o.AvgLifetimeMs, true
}

func (o *AuditStatsGroup) HasAvgLifetimeMs() bool {
	if o != nil && !IsNil(o.AvgLifetimeMs) {
		return true
	}

	return false
}

func (o *AuditStatsGroup) SetAvgLifetimeMs(v int64) {
	o.AvgLifetimeMs = &v
}

func (o *AuditStatsGroup) GetBuckets() []AuditStatsBucket {
	if o == nil || IsNil(o.Buckets) {
		var ret []AuditStatsBucket
		return ret
	}
	return o.Buckets
}

func (o *AuditStatsGroup) GetBucketsOk() ([]AuditStatsBucket, bool) {
	if o == nil || IsNil(o.Buckets) {
		return nil, false
	}
	return o.Buckets, true
}

func (o *AuditStatsGroup) HasBuckets() bool {
	if o != nil && !IsNil(o.Buckets) {
		return true
	}

	return false
}

func (o *AuditStatsGroup) SetBuckets(v []AuditStatsBucket) {
	o.Buckets = v
}

func (o *AuditStatsGroup) GetKey() string {
	if o == nil || IsNil(o.Key) {
		var ret string
		return ret
	}
	return *o.Key
}

func (o *AuditStatsGroup) GetKeyOk() (*string, bool) {
	if o == nil || IsNil(o.Key) {
		return nil, false
	}
	return o.Key, true
}

func (o *AuditStatsGroup) HasKey() bool {
	if o != nil && !IsNil(o.Key) {
		return true
	}

	return false
}

func (o *AuditStatsGroup) SetKey(v string) {
	o.Key = &v
}

func (o *AuditStatsGroup) GetMaxLifetimeMs() int64 {
	if o == nil || IsNil(o.MaxLifetimeMs) {
		var ret int64
		return ret
	}
	return *o.MaxLifetimeMs
}

func (o *AuditStatsGroup) GetMaxLifetimeMsOk() (*int64, bool) {
	if o == nil || IsNil(o.MaxLifetimeMs) {
		return nil, false
	}
	return o.MaxLifetimeMs, true
}

func (o *AuditStatsGroup) HasMaxLifetimeMs() bool {
	if o != nil && !IsNil(o.MaxLifetimeMs) {
		return true
	}

	return false
}

func (o *AuditStatsGroup) SetMaxLifetimeMs(v int64) {
	o.MaxLifetimeMs = &v
}

func (o *AuditStatsGroup) GetReleaseCount() int64 {
	if o == nil || IsNil(o.ReleaseCount) {
		var ret int64
		return ret
	}
	return *o.ReleaseCount
}

func (o *AuditStatsGroup) GetReleaseCountOk() (*int64, bool) {
	if o == nil || IsNil(o.ReleaseCount) {
		return nil, false
	}
	return o.ReleaseCount, true
}

func (o *AuditStatsGroup) HasReleaseCount() bool {
	if o != nil && !IsNil(o.ReleaseCount) {
		return true
	}

	return false
}

func (o *AuditStatsGroup) SetReleaseCount(v int64) {
	o.ReleaseCount = &v
}

func (o *AuditStatsGroup) GetTotalLifetimeMs() int64 {
	if o == nil || IsNil(o.TotalLifetimeMs) {
		var ret int64
		return ret
	}
	return *o.TotalLifetimeMs
}

func (o *AuditStatsGroup) GetTotalLifetimeMsOk() (*int64, bool) {
	if o == nil || IsNil(o.TotalLifetimeMs) {
		return nil, false
	}
	return o.TotalLifetimeMs, true
}

func (o *AuditStatsGroup) HasTotalLifetimeMs() bool {
	if o != nil && !IsNil(o.TotalLifetimeMs) {
		return true
	}

	return false
}

func (o *AuditStatsGroup) SetTotalLifetimeMs(v int64) {
	o.TotalLifetimeMs = &v
}

func (o AuditStatsGroup) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o AuditStatsGroup) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.AcquireCount) {
		toSerialize["acquireCount"] = o.AcquireCount
	}
	if !IsNil(o.AcquireFailureCount) {
		toSerialize["acquireFailureCount"] = o.AcquireFailureCount
	}
	if !IsNil(o.AvgLifetimeMs) {
		toSerialize["avgLifetimeMs"] = o.AvgLifetimeMs
	}
	if !IsNil(o.Buckets) {
		toSerialize["buckets"] = o.Buckets
	}
	if !IsNil(o.Key) {
		toSerialize["key"] = o.Key
	}
	if !IsNil(o.MaxLifetimeMs) {
		toSerialize["maxLifetimeMs"] = o.MaxLifetimeMs
	}
	if !IsNil(o.ReleaseCount) {
		toSerialize["releaseCount"] = o.ReleaseCount
	}
	if !IsNil(o.TotalLifetimeMs) {
		toSerialize["totalLifetimeMs"] = o.TotalLifetimeMs
	}
	return toSerialize, nil
}

type NullableAuditStatsGroup struct {
	value *AuditStatsGroup
	isSet bool
}

func (v NullableAuditStatsGroup) Get() *AuditStatsGroup {
	return v.value
}

func (v *NullableAuditStatsGroup) Set(val *AuditStatsGroup) {
	v.value = val
	v.isSet = true
}

func (v NullableAuditStatsGroup) IsSet() bool {
	return v.isSet
}

func (v *NullableAuditStatsGroup) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableAuditStatsGroup(val *AuditStatsGroup) *NullableAuditStatsGroup {
	return &NullableAuditStatsGroup{value: val, isSet: true}
}

func (v NullableAuditStatsGroup) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableAuditStatsGroup) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
