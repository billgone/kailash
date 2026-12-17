package kailashclient

import (
	"encoding/json"
	"time"
)

var _ MappedNullable = &SlotStatsSample{}

type SlotStatsSample struct {
	AgentId   *string    `json:"agentId,omitempty"`
	Category  *string    `json:"category,omitempty"`
	DocCount  *int64     `json:"docCount,omitempty"`
	Extra     *JsonNode  `json:"extra,omitempty"`
	Owner     *string    `json:"owner,omitempty"`
	SampledAt *time.Time `json:"sampledAt,omitempty"`
	SizeBytes *string    `json:"sizeBytes,omitempty"`
	SlotId    *string    `json:"slotId,omitempty"`
	TenantId  *string    `json:"tenantId,omitempty"`
}

func NewSlotStatsSample() *SlotStatsSample {
	this := SlotStatsSample{}
	return &this
}

func NewSlotStatsSampleWithDefaults() *SlotStatsSample {
	this := SlotStatsSample{}
	return &this
}

func (o *SlotStatsSample) GetAgentId() string {
	if o == nil || IsNil(o.AgentId) {
		var ret string
		return ret
	}
	return *o.AgentId
}

func (o *SlotStatsSample) GetAgentIdOk() (*string, bool) {
	if o == nil || IsNil(o.AgentId) {
		return nil, false
	}
	return o.AgentId, true
}

func (o *SlotStatsSample) HasAgentId() bool {
	if o != nil && !IsNil(o.AgentId) {
		return true
	}

	return false
}

func (o *SlotStatsSample) SetAgentId(v string) {
	o.AgentId = &v
}

func (o *SlotStatsSample) GetCategory() string {
	if o == nil || IsNil(o.Category) {
		var ret string
		return ret
	}
	return *o.Category
}

func (o *SlotStatsSample) GetCategoryOk() (*string, bool) {
	if o == nil || IsNil(o.Category) {
		return nil, false
	}
	return o.Category, true
}

func (o *SlotStatsSample) HasCategory() bool {
	if o != nil && !IsNil(o.Category) {
		return true
	}

	return false
}

func (o *SlotStatsSample) SetCategory(v string) {
	o.Category = &v
}

func (o *SlotStatsSample) GetDocCount() int64 {
	if o == nil || IsNil(o.DocCount) {
		var ret int64
		return ret
	}
	return *o.DocCount
}

func (o *SlotStatsSample) GetDocCountOk() (*int64, bool) {
	if o == nil || IsNil(o.DocCount) {
		return nil, false
	}
	return o.DocCount, true
}

func (o *SlotStatsSample) HasDocCount() bool {
	if o != nil && !IsNil(o.DocCount) {
		return true
	}

	return false
}

func (o *SlotStatsSample) SetDocCount(v int64) {
	o.DocCount = &v
}

func (o *SlotStatsSample) GetExtra() JsonNode {
	if o == nil || IsNil(o.Extra) {
		var ret JsonNode
		return ret
	}
	return *o.Extra
}

func (o *SlotStatsSample) GetExtraOk() (*JsonNode, bool) {
	if o == nil || IsNil(o.Extra) {
		return nil, false
	}
	return o.Extra, true
}

func (o *SlotStatsSample) HasExtra() bool {
	if o != nil && !IsNil(o.Extra) {
		return true
	}

	return false
}

func (o *SlotStatsSample) SetExtra(v JsonNode) {
	o.Extra = &v
}

func (o *SlotStatsSample) GetOwner() string {
	if o == nil || IsNil(o.Owner) {
		var ret string
		return ret
	}
	return *o.Owner
}

func (o *SlotStatsSample) GetOwnerOk() (*string, bool) {
	if o == nil || IsNil(o.Owner) {
		return nil, false
	}
	return o.Owner, true
}

func (o *SlotStatsSample) HasOwner() bool {
	if o != nil && !IsNil(o.Owner) {
		return true
	}

	return false
}

func (o *SlotStatsSample) SetOwner(v string) {
	o.Owner = &v
}

func (o *SlotStatsSample) GetSampledAt() time.Time {
	if o == nil || IsNil(o.SampledAt) {
		var ret time.Time
		return ret
	}
	return *o.SampledAt
}

func (o *SlotStatsSample) GetSampledAtOk() (*time.Time, bool) {
	if o == nil || IsNil(o.SampledAt) {
		return nil, false
	}
	return o.SampledAt, true
}

func (o *SlotStatsSample) HasSampledAt() bool {
	if o != nil && !IsNil(o.SampledAt) {
		return true
	}

	return false
}

func (o *SlotStatsSample) SetSampledAt(v time.Time) {
	o.SampledAt = &v
}

func (o *SlotStatsSample) GetSizeBytes() string {
	if o == nil || IsNil(o.SizeBytes) {
		var ret string
		return ret
	}
	return *o.SizeBytes
}

func (o *SlotStatsSample) GetSizeBytesOk() (*string, bool) {
	if o == nil || IsNil(o.SizeBytes) {
		return nil, false
	}
	return o.SizeBytes, true
}

func (o *SlotStatsSample) HasSizeBytes() bool {
	if o != nil && !IsNil(o.SizeBytes) {
		return true
	}

	return false
}

func (o *SlotStatsSample) SetSizeBytes(v string) {
	o.SizeBytes = &v
}

func (o *SlotStatsSample) GetSlotId() string {
	if o == nil || IsNil(o.SlotId) {
		var ret string
		return ret
	}
	return *o.SlotId
}

func (o *SlotStatsSample) GetSlotIdOk() (*string, bool) {
	if o == nil || IsNil(o.SlotId) {
		return nil, false
	}
	return o.SlotId, true
}

func (o *SlotStatsSample) HasSlotId() bool {
	if o != nil && !IsNil(o.SlotId) {
		return true
	}

	return false
}

func (o *SlotStatsSample) SetSlotId(v string) {
	o.SlotId = &v
}

func (o *SlotStatsSample) GetTenantId() string {
	if o == nil || IsNil(o.TenantId) {
		var ret string
		return ret
	}
	return *o.TenantId
}

func (o *SlotStatsSample) GetTenantIdOk() (*string, bool) {
	if o == nil || IsNil(o.TenantId) {
		return nil, false
	}
	return o.TenantId, true
}

func (o *SlotStatsSample) HasTenantId() bool {
	if o != nil && !IsNil(o.TenantId) {
		return true
	}

	return false
}

func (o *SlotStatsSample) SetTenantId(v string) {
	o.TenantId = &v
}

func (o SlotStatsSample) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o SlotStatsSample) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.AgentId) {
		toSerialize["agentId"] = o.AgentId
	}
	if !IsNil(o.Category) {
		toSerialize["category"] = o.Category
	}
	if !IsNil(o.DocCount) {
		toSerialize["docCount"] = o.DocCount
	}
	if !IsNil(o.Extra) {
		toSerialize["extra"] = o.Extra
	}
	if !IsNil(o.Owner) {
		toSerialize["owner"] = o.Owner
	}
	if !IsNil(o.SampledAt) {
		toSerialize["sampledAt"] = o.SampledAt
	}
	if !IsNil(o.SizeBytes) {
		toSerialize["sizeBytes"] = o.SizeBytes
	}
	if !IsNil(o.SlotId) {
		toSerialize["slotId"] = o.SlotId
	}
	if !IsNil(o.TenantId) {
		toSerialize["tenantId"] = o.TenantId
	}
	return toSerialize, nil
}

type NullableSlotStatsSample struct {
	value *SlotStatsSample
	isSet bool
}

func (v NullableSlotStatsSample) Get() *SlotStatsSample {
	return v.value
}

func (v *NullableSlotStatsSample) Set(val *SlotStatsSample) {
	v.value = val
	v.isSet = true
}

func (v NullableSlotStatsSample) IsSet() bool {
	return v.isSet
}

func (v *NullableSlotStatsSample) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableSlotStatsSample(val *SlotStatsSample) *NullableSlotStatsSample {
	return &NullableSlotStatsSample{value: val, isSet: true}
}

func (v NullableSlotStatsSample) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableSlotStatsSample) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
