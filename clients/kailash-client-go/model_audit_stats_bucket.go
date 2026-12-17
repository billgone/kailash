package kailashclient

import (
	"encoding/json"
	"time"
)

var _ MappedNullable = &AuditStatsBucket{}

type AuditStatsBucket struct {
	AcquireCount        *int64     `json:"acquireCount,omitempty"`
	AcquireFailureCount *int64     `json:"acquireFailureCount,omitempty"`
	AvgLifetimeMs       *int64     `json:"avgLifetimeMs,omitempty"`
	BucketStart         *time.Time `json:"bucketStart,omitempty"`
	MaxLifetimeMs       *int64     `json:"maxLifetimeMs,omitempty"`
	ReleaseCount        *int64     `json:"releaseCount,omitempty"`
	TotalLifetimeMs     *int64     `json:"totalLifetimeMs,omitempty"`
}

func NewAuditStatsBucket() *AuditStatsBucket {
	this := AuditStatsBucket{}
	return &this
}

func NewAuditStatsBucketWithDefaults() *AuditStatsBucket {
	this := AuditStatsBucket{}
	return &this
}

func (o *AuditStatsBucket) GetAcquireCount() int64 {
	if o == nil || IsNil(o.AcquireCount) {
		var ret int64
		return ret
	}
	return *o.AcquireCount
}

func (o *AuditStatsBucket) GetAcquireCountOk() (*int64, bool) {
	if o == nil || IsNil(o.AcquireCount) {
		return nil, false
	}
	return o.AcquireCount, true
}

func (o *AuditStatsBucket) HasAcquireCount() bool {
	if o != nil && !IsNil(o.AcquireCount) {
		return true
	}

	return false
}

func (o *AuditStatsBucket) SetAcquireCount(v int64) {
	o.AcquireCount = &v
}

func (o *AuditStatsBucket) GetAcquireFailureCount() int64 {
	if o == nil || IsNil(o.AcquireFailureCount) {
		var ret int64
		return ret
	}
	return *o.AcquireFailureCount
}

func (o *AuditStatsBucket) GetAcquireFailureCountOk() (*int64, bool) {
	if o == nil || IsNil(o.AcquireFailureCount) {
		return nil, false
	}
	return o.AcquireFailureCount, true
}

func (o *AuditStatsBucket) HasAcquireFailureCount() bool {
	if o != nil && !IsNil(o.AcquireFailureCount) {
		return true
	}

	return false
}

func (o *AuditStatsBucket) SetAcquireFailureCount(v int64) {
	o.AcquireFailureCount = &v
}

func (o *AuditStatsBucket) GetAvgLifetimeMs() int64 {
	if o == nil || IsNil(o.AvgLifetimeMs) {
		var ret int64
		return ret
	}
	return *o.AvgLifetimeMs
}

func (o *AuditStatsBucket) GetAvgLifetimeMsOk() (*int64, bool) {
	if o == nil || IsNil(o.AvgLifetimeMs) {
		return nil, false
	}
	return o.AvgLifetimeMs, true
}

func (o *AuditStatsBucket) HasAvgLifetimeMs() bool {
	if o != nil && !IsNil(o.AvgLifetimeMs) {
		return true
	}

	return false
}

func (o *AuditStatsBucket) SetAvgLifetimeMs(v int64) {
	o.AvgLifetimeMs = &v
}

func (o *AuditStatsBucket) GetBucketStart() time.Time {
	if o == nil || IsNil(o.BucketStart) {
		var ret time.Time
		return ret
	}
	return *o.BucketStart
}

func (o *AuditStatsBucket) GetBucketStartOk() (*time.Time, bool) {
	if o == nil || IsNil(o.BucketStart) {
		return nil, false
	}
	return o.BucketStart, true
}

func (o *AuditStatsBucket) HasBucketStart() bool {
	if o != nil && !IsNil(o.BucketStart) {
		return true
	}

	return false
}

func (o *AuditStatsBucket) SetBucketStart(v time.Time) {
	o.BucketStart = &v
}

func (o *AuditStatsBucket) GetMaxLifetimeMs() int64 {
	if o == nil || IsNil(o.MaxLifetimeMs) {
		var ret int64
		return ret
	}
	return *o.MaxLifetimeMs
}

func (o *AuditStatsBucket) GetMaxLifetimeMsOk() (*int64, bool) {
	if o == nil || IsNil(o.MaxLifetimeMs) {
		return nil, false
	}
	return o.MaxLifetimeMs, true
}

func (o *AuditStatsBucket) HasMaxLifetimeMs() bool {
	if o != nil && !IsNil(o.MaxLifetimeMs) {
		return true
	}

	return false
}

func (o *AuditStatsBucket) SetMaxLifetimeMs(v int64) {
	o.MaxLifetimeMs = &v
}

func (o *AuditStatsBucket) GetReleaseCount() int64 {
	if o == nil || IsNil(o.ReleaseCount) {
		var ret int64
		return ret
	}
	return *o.ReleaseCount
}

func (o *AuditStatsBucket) GetReleaseCountOk() (*int64, bool) {
	if o == nil || IsNil(o.ReleaseCount) {
		return nil, false
	}
	return o.ReleaseCount, true
}

func (o *AuditStatsBucket) HasReleaseCount() bool {
	if o != nil && !IsNil(o.ReleaseCount) {
		return true
	}

	return false
}

func (o *AuditStatsBucket) SetReleaseCount(v int64) {
	o.ReleaseCount = &v
}

func (o *AuditStatsBucket) GetTotalLifetimeMs() int64 {
	if o == nil || IsNil(o.TotalLifetimeMs) {
		var ret int64
		return ret
	}
	return *o.TotalLifetimeMs
}

func (o *AuditStatsBucket) GetTotalLifetimeMsOk() (*int64, bool) {
	if o == nil || IsNil(o.TotalLifetimeMs) {
		return nil, false
	}
	return o.TotalLifetimeMs, true
}

func (o *AuditStatsBucket) HasTotalLifetimeMs() bool {
	if o != nil && !IsNil(o.TotalLifetimeMs) {
		return true
	}

	return false
}

func (o *AuditStatsBucket) SetTotalLifetimeMs(v int64) {
	o.TotalLifetimeMs = &v
}

func (o AuditStatsBucket) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o AuditStatsBucket) ToMap() (map[string]interface{}, error) {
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
	if !IsNil(o.BucketStart) {
		toSerialize["bucketStart"] = o.BucketStart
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

type NullableAuditStatsBucket struct {
	value *AuditStatsBucket
	isSet bool
}

func (v NullableAuditStatsBucket) Get() *AuditStatsBucket {
	return v.value
}

func (v *NullableAuditStatsBucket) Set(val *AuditStatsBucket) {
	v.value = val
	v.isSet = true
}

func (v NullableAuditStatsBucket) IsSet() bool {
	return v.isSet
}

func (v *NullableAuditStatsBucket) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableAuditStatsBucket(val *AuditStatsBucket) *NullableAuditStatsBucket {
	return &NullableAuditStatsBucket{value: val, isSet: true}
}

func (v NullableAuditStatsBucket) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableAuditStatsBucket) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
