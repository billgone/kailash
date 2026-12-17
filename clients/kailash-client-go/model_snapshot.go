package kailashclient

import (
	"encoding/json"
	"time"
)

var _ MappedNullable = &Snapshot{}

type Snapshot struct {
	AgentId             *string    `json:"agentId,omitempty"`
	AutoDeleteOnRelease *bool      `json:"autoDeleteOnRelease,omitempty"`
	Category            *string    `json:"category,omitempty"`
	CreatedAt           *time.Time `json:"createdAt,omitempty"`
	SizeBytes           *int64     `json:"sizeBytes,omitempty"`
	SlotId              *string    `json:"slotId,omitempty"`
	SnapshotId          *string    `json:"snapshotId,omitempty"`
	TenantId            *string    `json:"tenantId,omitempty"`
}

func NewSnapshot() *Snapshot {
	this := Snapshot{}
	return &this
}

func NewSnapshotWithDefaults() *Snapshot {
	this := Snapshot{}
	return &this
}

func (o *Snapshot) GetAgentId() string {
	if o == nil || IsNil(o.AgentId) {
		var ret string
		return ret
	}
	return *o.AgentId
}

func (o *Snapshot) GetAgentIdOk() (*string, bool) {
	if o == nil || IsNil(o.AgentId) {
		return nil, false
	}
	return o.AgentId, true
}

func (o *Snapshot) HasAgentId() bool {
	if o != nil && !IsNil(o.AgentId) {
		return true
	}

	return false
}

func (o *Snapshot) SetAgentId(v string) {
	o.AgentId = &v
}

func (o *Snapshot) GetAutoDeleteOnRelease() bool {
	if o == nil || IsNil(o.AutoDeleteOnRelease) {
		var ret bool
		return ret
	}
	return *o.AutoDeleteOnRelease
}

func (o *Snapshot) GetAutoDeleteOnReleaseOk() (*bool, bool) {
	if o == nil || IsNil(o.AutoDeleteOnRelease) {
		return nil, false
	}
	return o.AutoDeleteOnRelease, true
}

func (o *Snapshot) HasAutoDeleteOnRelease() bool {
	if o != nil && !IsNil(o.AutoDeleteOnRelease) {
		return true
	}

	return false
}

func (o *Snapshot) SetAutoDeleteOnRelease(v bool) {
	o.AutoDeleteOnRelease = &v
}

func (o *Snapshot) GetCategory() string {
	if o == nil || IsNil(o.Category) {
		var ret string
		return ret
	}
	return *o.Category
}

func (o *Snapshot) GetCategoryOk() (*string, bool) {
	if o == nil || IsNil(o.Category) {
		return nil, false
	}
	return o.Category, true
}

func (o *Snapshot) HasCategory() bool {
	if o != nil && !IsNil(o.Category) {
		return true
	}

	return false
}

func (o *Snapshot) SetCategory(v string) {
	o.Category = &v
}

func (o *Snapshot) GetCreatedAt() time.Time {
	if o == nil || IsNil(o.CreatedAt) {
		var ret time.Time
		return ret
	}
	return *o.CreatedAt
}

func (o *Snapshot) GetCreatedAtOk() (*time.Time, bool) {
	if o == nil || IsNil(o.CreatedAt) {
		return nil, false
	}
	return o.CreatedAt, true
}

func (o *Snapshot) HasCreatedAt() bool {
	if o != nil && !IsNil(o.CreatedAt) {
		return true
	}

	return false
}

func (o *Snapshot) SetCreatedAt(v time.Time) {
	o.CreatedAt = &v
}

func (o *Snapshot) GetSizeBytes() int64 {
	if o == nil || IsNil(o.SizeBytes) {
		var ret int64
		return ret
	}
	return *o.SizeBytes
}

func (o *Snapshot) GetSizeBytesOk() (*int64, bool) {
	if o == nil || IsNil(o.SizeBytes) {
		return nil, false
	}
	return o.SizeBytes, true
}

func (o *Snapshot) HasSizeBytes() bool {
	if o != nil && !IsNil(o.SizeBytes) {
		return true
	}

	return false
}

func (o *Snapshot) SetSizeBytes(v int64) {
	o.SizeBytes = &v
}

func (o *Snapshot) GetSlotId() string {
	if o == nil || IsNil(o.SlotId) {
		var ret string
		return ret
	}
	return *o.SlotId
}

func (o *Snapshot) GetSlotIdOk() (*string, bool) {
	if o == nil || IsNil(o.SlotId) {
		return nil, false
	}
	return o.SlotId, true
}

func (o *Snapshot) HasSlotId() bool {
	if o != nil && !IsNil(o.SlotId) {
		return true
	}

	return false
}

func (o *Snapshot) SetSlotId(v string) {
	o.SlotId = &v
}

func (o *Snapshot) GetSnapshotId() string {
	if o == nil || IsNil(o.SnapshotId) {
		var ret string
		return ret
	}
	return *o.SnapshotId
}

func (o *Snapshot) GetSnapshotIdOk() (*string, bool) {
	if o == nil || IsNil(o.SnapshotId) {
		return nil, false
	}
	return o.SnapshotId, true
}

func (o *Snapshot) HasSnapshotId() bool {
	if o != nil && !IsNil(o.SnapshotId) {
		return true
	}

	return false
}

func (o *Snapshot) SetSnapshotId(v string) {
	o.SnapshotId = &v
}

func (o *Snapshot) GetTenantId() string {
	if o == nil || IsNil(o.TenantId) {
		var ret string
		return ret
	}
	return *o.TenantId
}

func (o *Snapshot) GetTenantIdOk() (*string, bool) {
	if o == nil || IsNil(o.TenantId) {
		return nil, false
	}
	return o.TenantId, true
}

func (o *Snapshot) HasTenantId() bool {
	if o != nil && !IsNil(o.TenantId) {
		return true
	}

	return false
}

func (o *Snapshot) SetTenantId(v string) {
	o.TenantId = &v
}

func (o Snapshot) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o Snapshot) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.AgentId) {
		toSerialize["agentId"] = o.AgentId
	}
	if !IsNil(o.AutoDeleteOnRelease) {
		toSerialize["autoDeleteOnRelease"] = o.AutoDeleteOnRelease
	}
	if !IsNil(o.Category) {
		toSerialize["category"] = o.Category
	}
	if !IsNil(o.CreatedAt) {
		toSerialize["createdAt"] = o.CreatedAt
	}
	if !IsNil(o.SizeBytes) {
		toSerialize["sizeBytes"] = o.SizeBytes
	}
	if !IsNil(o.SlotId) {
		toSerialize["slotId"] = o.SlotId
	}
	if !IsNil(o.SnapshotId) {
		toSerialize["snapshotId"] = o.SnapshotId
	}
	if !IsNil(o.TenantId) {
		toSerialize["tenantId"] = o.TenantId
	}
	return toSerialize, nil
}

type NullableSnapshot struct {
	value *Snapshot
	isSet bool
}

func (v NullableSnapshot) Get() *Snapshot {
	return v.value
}

func (v *NullableSnapshot) Set(val *Snapshot) {
	v.value = val
	v.isSet = true
}

func (v NullableSnapshot) IsSet() bool {
	return v.isSet
}

func (v *NullableSnapshot) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableSnapshot(val *Snapshot) *NullableSnapshot {
	return &NullableSnapshot{value: val, isSet: true}
}

func (v NullableSnapshot) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableSnapshot) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
