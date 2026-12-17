package kailashclient

import (
	"encoding/json"
	"time"
)

var _ MappedNullable = &TenantResponse{}

type TenantResponse struct {
	CreatedAt         *time.Time `json:"createdAt,omitempty"`
	ProviderFallback  *bool      `json:"providerFallback,omitempty"`
	ProviderSlotQuota *int32     `json:"providerSlotQuota,omitempty"`
	SitePriority      []string   `json:"sitePriority,omitempty"`
	TenantId          *string    `json:"tenantId,omitempty"`
	UpdatedAt         *time.Time `json:"updatedAt,omitempty"`
}

func NewTenantResponse() *TenantResponse {
	this := TenantResponse{}
	return &this
}

func NewTenantResponseWithDefaults() *TenantResponse {
	this := TenantResponse{}
	return &this
}

func (o *TenantResponse) GetCreatedAt() time.Time {
	if o == nil || IsNil(o.CreatedAt) {
		var ret time.Time
		return ret
	}
	return *o.CreatedAt
}

func (o *TenantResponse) GetCreatedAtOk() (*time.Time, bool) {
	if o == nil || IsNil(o.CreatedAt) {
		return nil, false
	}
	return o.CreatedAt, true
}

func (o *TenantResponse) HasCreatedAt() bool {
	if o != nil && !IsNil(o.CreatedAt) {
		return true
	}

	return false
}

func (o *TenantResponse) SetCreatedAt(v time.Time) {
	o.CreatedAt = &v
}

func (o *TenantResponse) GetProviderFallback() bool {
	if o == nil || IsNil(o.ProviderFallback) {
		var ret bool
		return ret
	}
	return *o.ProviderFallback
}

func (o *TenantResponse) GetProviderFallbackOk() (*bool, bool) {
	if o == nil || IsNil(o.ProviderFallback) {
		return nil, false
	}
	return o.ProviderFallback, true
}

func (o *TenantResponse) HasProviderFallback() bool {
	if o != nil && !IsNil(o.ProviderFallback) {
		return true
	}

	return false
}

func (o *TenantResponse) SetProviderFallback(v bool) {
	o.ProviderFallback = &v
}

func (o *TenantResponse) GetProviderSlotQuota() int32 {
	if o == nil || IsNil(o.ProviderSlotQuota) {
		var ret int32
		return ret
	}
	return *o.ProviderSlotQuota
}

func (o *TenantResponse) GetProviderSlotQuotaOk() (*int32, bool) {
	if o == nil || IsNil(o.ProviderSlotQuota) {
		return nil, false
	}
	return o.ProviderSlotQuota, true
}

func (o *TenantResponse) HasProviderSlotQuota() bool {
	if o != nil && !IsNil(o.ProviderSlotQuota) {
		return true
	}

	return false
}

func (o *TenantResponse) SetProviderSlotQuota(v int32) {
	o.ProviderSlotQuota = &v
}

func (o *TenantResponse) GetSitePriority() []string {
	if o == nil || IsNil(o.SitePriority) {
		var ret []string
		return ret
	}
	return o.SitePriority
}

func (o *TenantResponse) GetSitePriorityOk() ([]string, bool) {
	if o == nil || IsNil(o.SitePriority) {
		return nil, false
	}
	return o.SitePriority, true
}

func (o *TenantResponse) HasSitePriority() bool {
	if o != nil && !IsNil(o.SitePriority) {
		return true
	}

	return false
}

func (o *TenantResponse) SetSitePriority(v []string) {
	o.SitePriority = v
}

func (o *TenantResponse) GetTenantId() string {
	if o == nil || IsNil(o.TenantId) {
		var ret string
		return ret
	}
	return *o.TenantId
}

func (o *TenantResponse) GetTenantIdOk() (*string, bool) {
	if o == nil || IsNil(o.TenantId) {
		return nil, false
	}
	return o.TenantId, true
}

func (o *TenantResponse) HasTenantId() bool {
	if o != nil && !IsNil(o.TenantId) {
		return true
	}

	return false
}

func (o *TenantResponse) SetTenantId(v string) {
	o.TenantId = &v
}

func (o *TenantResponse) GetUpdatedAt() time.Time {
	if o == nil || IsNil(o.UpdatedAt) {
		var ret time.Time
		return ret
	}
	return *o.UpdatedAt
}

func (o *TenantResponse) GetUpdatedAtOk() (*time.Time, bool) {
	if o == nil || IsNil(o.UpdatedAt) {
		return nil, false
	}
	return o.UpdatedAt, true
}

func (o *TenantResponse) HasUpdatedAt() bool {
	if o != nil && !IsNil(o.UpdatedAt) {
		return true
	}

	return false
}

func (o *TenantResponse) SetUpdatedAt(v time.Time) {
	o.UpdatedAt = &v
}

func (o TenantResponse) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o TenantResponse) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.CreatedAt) {
		toSerialize["createdAt"] = o.CreatedAt
	}
	if !IsNil(o.ProviderFallback) {
		toSerialize["providerFallback"] = o.ProviderFallback
	}
	if !IsNil(o.ProviderSlotQuota) {
		toSerialize["providerSlotQuota"] = o.ProviderSlotQuota
	}
	if !IsNil(o.SitePriority) {
		toSerialize["sitePriority"] = o.SitePriority
	}
	if !IsNil(o.TenantId) {
		toSerialize["tenantId"] = o.TenantId
	}
	if !IsNil(o.UpdatedAt) {
		toSerialize["updatedAt"] = o.UpdatedAt
	}
	return toSerialize, nil
}

type NullableTenantResponse struct {
	value *TenantResponse
	isSet bool
}

func (v NullableTenantResponse) Get() *TenantResponse {
	return v.value
}

func (v *NullableTenantResponse) Set(val *TenantResponse) {
	v.value = val
	v.isSet = true
}

func (v NullableTenantResponse) IsSet() bool {
	return v.isSet
}

func (v *NullableTenantResponse) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableTenantResponse(val *TenantResponse) *NullableTenantResponse {
	return &NullableTenantResponse{value: val, isSet: true}
}

func (v NullableTenantResponse) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableTenantResponse) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
