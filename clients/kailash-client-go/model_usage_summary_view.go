package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &UsageSummaryView{}

type UsageSummaryView struct {
	AcquireCount        *int64      `json:"acquireCount,omitempty"`
	AcquireFailureCount *int64      `json:"acquireFailureCount,omitempty"`
	AvgLifetimeMs       *int64      `json:"avgLifetimeMs,omitempty"`
	LatestHour          *LatestHour `json:"latestHour,omitempty"`
	MaxLifetimeMs       *int64      `json:"maxLifetimeMs,omitempty"`
	OwnerUserId         *string     `json:"ownerUserId,omitempty"`
	ReleaseCount        *int64      `json:"releaseCount,omitempty"`
	SnapshotBytesTotal  *int64      `json:"snapshotBytesTotal,omitempty"`
	SnapshotCount       *int64      `json:"snapshotCount,omitempty"`
	TotalLifetimeMs     *int64      `json:"totalLifetimeMs,omitempty"`
	Username            *string     `json:"username,omitempty"`
}

func NewUsageSummaryView() *UsageSummaryView {
	this := UsageSummaryView{}
	return &this
}

func NewUsageSummaryViewWithDefaults() *UsageSummaryView {
	this := UsageSummaryView{}
	return &this
}

func (o *UsageSummaryView) GetAcquireCount() int64 {
	if o == nil || IsNil(o.AcquireCount) {
		var ret int64
		return ret
	}
	return *o.AcquireCount
}

func (o *UsageSummaryView) GetAcquireCountOk() (*int64, bool) {
	if o == nil || IsNil(o.AcquireCount) {
		return nil, false
	}
	return o.AcquireCount, true
}

func (o *UsageSummaryView) HasAcquireCount() bool {
	if o != nil && !IsNil(o.AcquireCount) {
		return true
	}

	return false
}

func (o *UsageSummaryView) SetAcquireCount(v int64) {
	o.AcquireCount = &v
}

func (o *UsageSummaryView) GetAcquireFailureCount() int64 {
	if o == nil || IsNil(o.AcquireFailureCount) {
		var ret int64
		return ret
	}
	return *o.AcquireFailureCount
}

func (o *UsageSummaryView) GetAcquireFailureCountOk() (*int64, bool) {
	if o == nil || IsNil(o.AcquireFailureCount) {
		return nil, false
	}
	return o.AcquireFailureCount, true
}

func (o *UsageSummaryView) HasAcquireFailureCount() bool {
	if o != nil && !IsNil(o.AcquireFailureCount) {
		return true
	}

	return false
}

func (o *UsageSummaryView) SetAcquireFailureCount(v int64) {
	o.AcquireFailureCount = &v
}

func (o *UsageSummaryView) GetAvgLifetimeMs() int64 {
	if o == nil || IsNil(o.AvgLifetimeMs) {
		var ret int64
		return ret
	}
	return *o.AvgLifetimeMs
}

func (o *UsageSummaryView) GetAvgLifetimeMsOk() (*int64, bool) {
	if o == nil || IsNil(o.AvgLifetimeMs) {
		return nil, false
	}
	return o.AvgLifetimeMs, true
}

func (o *UsageSummaryView) HasAvgLifetimeMs() bool {
	if o != nil && !IsNil(o.AvgLifetimeMs) {
		return true
	}

	return false
}

func (o *UsageSummaryView) SetAvgLifetimeMs(v int64) {
	o.AvgLifetimeMs = &v
}

func (o *UsageSummaryView) GetLatestHour() LatestHour {
	if o == nil || IsNil(o.LatestHour) {
		var ret LatestHour
		return ret
	}
	return *o.LatestHour
}

func (o *UsageSummaryView) GetLatestHourOk() (*LatestHour, bool) {
	if o == nil || IsNil(o.LatestHour) {
		return nil, false
	}
	return o.LatestHour, true
}

func (o *UsageSummaryView) HasLatestHour() bool {
	if o != nil && !IsNil(o.LatestHour) {
		return true
	}

	return false
}

func (o *UsageSummaryView) SetLatestHour(v LatestHour) {
	o.LatestHour = &v
}

func (o *UsageSummaryView) GetMaxLifetimeMs() int64 {
	if o == nil || IsNil(o.MaxLifetimeMs) {
		var ret int64
		return ret
	}
	return *o.MaxLifetimeMs
}

func (o *UsageSummaryView) GetMaxLifetimeMsOk() (*int64, bool) {
	if o == nil || IsNil(o.MaxLifetimeMs) {
		return nil, false
	}
	return o.MaxLifetimeMs, true
}

func (o *UsageSummaryView) HasMaxLifetimeMs() bool {
	if o != nil && !IsNil(o.MaxLifetimeMs) {
		return true
	}

	return false
}

func (o *UsageSummaryView) SetMaxLifetimeMs(v int64) {
	o.MaxLifetimeMs = &v
}

func (o *UsageSummaryView) GetOwnerUserId() string {
	if o == nil || IsNil(o.OwnerUserId) {
		var ret string
		return ret
	}
	return *o.OwnerUserId
}

func (o *UsageSummaryView) GetOwnerUserIdOk() (*string, bool) {
	if o == nil || IsNil(o.OwnerUserId) {
		return nil, false
	}
	return o.OwnerUserId, true
}

func (o *UsageSummaryView) HasOwnerUserId() bool {
	if o != nil && !IsNil(o.OwnerUserId) {
		return true
	}

	return false
}

func (o *UsageSummaryView) SetOwnerUserId(v string) {
	o.OwnerUserId = &v
}

func (o *UsageSummaryView) GetReleaseCount() int64 {
	if o == nil || IsNil(o.ReleaseCount) {
		var ret int64
		return ret
	}
	return *o.ReleaseCount
}

func (o *UsageSummaryView) GetReleaseCountOk() (*int64, bool) {
	if o == nil || IsNil(o.ReleaseCount) {
		return nil, false
	}
	return o.ReleaseCount, true
}

func (o *UsageSummaryView) HasReleaseCount() bool {
	if o != nil && !IsNil(o.ReleaseCount) {
		return true
	}

	return false
}

func (o *UsageSummaryView) SetReleaseCount(v int64) {
	o.ReleaseCount = &v
}

func (o *UsageSummaryView) GetSnapshotBytesTotal() int64 {
	if o == nil || IsNil(o.SnapshotBytesTotal) {
		var ret int64
		return ret
	}
	return *o.SnapshotBytesTotal
}

func (o *UsageSummaryView) GetSnapshotBytesTotalOk() (*int64, bool) {
	if o == nil || IsNil(o.SnapshotBytesTotal) {
		return nil, false
	}
	return o.SnapshotBytesTotal, true
}

func (o *UsageSummaryView) HasSnapshotBytesTotal() bool {
	if o != nil && !IsNil(o.SnapshotBytesTotal) {
		return true
	}

	return false
}

func (o *UsageSummaryView) SetSnapshotBytesTotal(v int64) {
	o.SnapshotBytesTotal = &v
}

func (o *UsageSummaryView) GetSnapshotCount() int64 {
	if o == nil || IsNil(o.SnapshotCount) {
		var ret int64
		return ret
	}
	return *o.SnapshotCount
}

func (o *UsageSummaryView) GetSnapshotCountOk() (*int64, bool) {
	if o == nil || IsNil(o.SnapshotCount) {
		return nil, false
	}
	return o.SnapshotCount, true
}

func (o *UsageSummaryView) HasSnapshotCount() bool {
	if o != nil && !IsNil(o.SnapshotCount) {
		return true
	}

	return false
}

func (o *UsageSummaryView) SetSnapshotCount(v int64) {
	o.SnapshotCount = &v
}

func (o *UsageSummaryView) GetTotalLifetimeMs() int64 {
	if o == nil || IsNil(o.TotalLifetimeMs) {
		var ret int64
		return ret
	}
	return *o.TotalLifetimeMs
}

func (o *UsageSummaryView) GetTotalLifetimeMsOk() (*int64, bool) {
	if o == nil || IsNil(o.TotalLifetimeMs) {
		return nil, false
	}
	return o.TotalLifetimeMs, true
}

func (o *UsageSummaryView) HasTotalLifetimeMs() bool {
	if o != nil && !IsNil(o.TotalLifetimeMs) {
		return true
	}

	return false
}

func (o *UsageSummaryView) SetTotalLifetimeMs(v int64) {
	o.TotalLifetimeMs = &v
}

func (o *UsageSummaryView) GetUsername() string {
	if o == nil || IsNil(o.Username) {
		var ret string
		return ret
	}
	return *o.Username
}

func (o *UsageSummaryView) GetUsernameOk() (*string, bool) {
	if o == nil || IsNil(o.Username) {
		return nil, false
	}
	return o.Username, true
}

func (o *UsageSummaryView) HasUsername() bool {
	if o != nil && !IsNil(o.Username) {
		return true
	}

	return false
}

func (o *UsageSummaryView) SetUsername(v string) {
	o.Username = &v
}

func (o UsageSummaryView) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o UsageSummaryView) ToMap() (map[string]interface{}, error) {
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
	if !IsNil(o.LatestHour) {
		toSerialize["latestHour"] = o.LatestHour
	}
	if !IsNil(o.MaxLifetimeMs) {
		toSerialize["maxLifetimeMs"] = o.MaxLifetimeMs
	}
	if !IsNil(o.OwnerUserId) {
		toSerialize["ownerUserId"] = o.OwnerUserId
	}
	if !IsNil(o.ReleaseCount) {
		toSerialize["releaseCount"] = o.ReleaseCount
	}
	if !IsNil(o.SnapshotBytesTotal) {
		toSerialize["snapshotBytesTotal"] = o.SnapshotBytesTotal
	}
	if !IsNil(o.SnapshotCount) {
		toSerialize["snapshotCount"] = o.SnapshotCount
	}
	if !IsNil(o.TotalLifetimeMs) {
		toSerialize["totalLifetimeMs"] = o.TotalLifetimeMs
	}
	if !IsNil(o.Username) {
		toSerialize["username"] = o.Username
	}
	return toSerialize, nil
}

type NullableUsageSummaryView struct {
	value *UsageSummaryView
	isSet bool
}

func (v NullableUsageSummaryView) Get() *UsageSummaryView {
	return v.value
}

func (v *NullableUsageSummaryView) Set(val *UsageSummaryView) {
	v.value = val
	v.isSet = true
}

func (v NullableUsageSummaryView) IsSet() bool {
	return v.isSet
}

func (v *NullableUsageSummaryView) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableUsageSummaryView(val *UsageSummaryView) *NullableUsageSummaryView {
	return &NullableUsageSummaryView{value: val, isSet: true}
}

func (v NullableUsageSummaryView) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableUsageSummaryView) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
