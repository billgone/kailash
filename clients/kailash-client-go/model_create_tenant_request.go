package kailashclient

import (
	"bytes"
	"encoding/json"
	"fmt"
)

var _ MappedNullable = &CreateTenantRequest{}

type CreateTenantRequest struct {
	ProviderFallback  bool     `json:"providerFallback"`
	ProviderSlotQuota *int32   `json:"providerSlotQuota,omitempty"`
	SitePriority      []string `json:"sitePriority,omitempty"`
	TenantId          string   `json:"tenantId"`
}

type _CreateTenantRequest CreateTenantRequest

func NewCreateTenantRequest(providerFallback bool, tenantId string) *CreateTenantRequest {
	this := CreateTenantRequest{}
	this.ProviderFallback = providerFallback
	this.TenantId = tenantId
	return &this
}

func NewCreateTenantRequestWithDefaults() *CreateTenantRequest {
	this := CreateTenantRequest{}
	return &this
}

func (o *CreateTenantRequest) GetProviderFallback() bool {
	if o == nil {
		var ret bool
		return ret
	}

	return o.ProviderFallback
}

func (o *CreateTenantRequest) GetProviderFallbackOk() (*bool, bool) {
	if o == nil {
		return nil, false
	}
	return &o.ProviderFallback, true
}

func (o *CreateTenantRequest) SetProviderFallback(v bool) {
	o.ProviderFallback = v
}

func (o *CreateTenantRequest) GetProviderSlotQuota() int32 {
	if o == nil || IsNil(o.ProviderSlotQuota) {
		var ret int32
		return ret
	}
	return *o.ProviderSlotQuota
}

func (o *CreateTenantRequest) GetProviderSlotQuotaOk() (*int32, bool) {
	if o == nil || IsNil(o.ProviderSlotQuota) {
		return nil, false
	}
	return o.ProviderSlotQuota, true
}

func (o *CreateTenantRequest) HasProviderSlotQuota() bool {
	if o != nil && !IsNil(o.ProviderSlotQuota) {
		return true
	}

	return false
}

func (o *CreateTenantRequest) SetProviderSlotQuota(v int32) {
	o.ProviderSlotQuota = &v
}

func (o *CreateTenantRequest) GetSitePriority() []string {
	if o == nil || IsNil(o.SitePriority) {
		var ret []string
		return ret
	}
	return o.SitePriority
}

func (o *CreateTenantRequest) GetSitePriorityOk() ([]string, bool) {
	if o == nil || IsNil(o.SitePriority) {
		return nil, false
	}
	return o.SitePriority, true
}

func (o *CreateTenantRequest) HasSitePriority() bool {
	if o != nil && !IsNil(o.SitePriority) {
		return true
	}

	return false
}

func (o *CreateTenantRequest) SetSitePriority(v []string) {
	o.SitePriority = v
}

func (o *CreateTenantRequest) GetTenantId() string {
	if o == nil {
		var ret string
		return ret
	}

	return o.TenantId
}

func (o *CreateTenantRequest) GetTenantIdOk() (*string, bool) {
	if o == nil {
		return nil, false
	}
	return &o.TenantId, true
}

func (o *CreateTenantRequest) SetTenantId(v string) {
	o.TenantId = v
}

func (o CreateTenantRequest) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o CreateTenantRequest) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	toSerialize["providerFallback"] = o.ProviderFallback
	if !IsNil(o.ProviderSlotQuota) {
		toSerialize["providerSlotQuota"] = o.ProviderSlotQuota
	}
	if !IsNil(o.SitePriority) {
		toSerialize["sitePriority"] = o.SitePriority
	}
	toSerialize["tenantId"] = o.TenantId
	return toSerialize, nil
}

func (o *CreateTenantRequest) UnmarshalJSON(data []byte) (err error) {
	requiredProperties := []string{
		"providerFallback",
		"tenantId",
	}

	allProperties := make(map[string]interface{})

	err = json.Unmarshal(data, &allProperties)

	if err != nil {
		return err
	}

	for _, requiredProperty := range requiredProperties {
		if _, exists := allProperties[requiredProperty]; !exists {
			return fmt.Errorf("no value given for required property %v", requiredProperty)
		}
	}

	varCreateTenantRequest := _CreateTenantRequest{}

	decoder := json.NewDecoder(bytes.NewReader(data))
	decoder.DisallowUnknownFields()
	err = decoder.Decode(&varCreateTenantRequest)

	if err != nil {
		return err
	}

	*o = CreateTenantRequest(varCreateTenantRequest)

	return err
}

type NullableCreateTenantRequest struct {
	value *CreateTenantRequest
	isSet bool
}

func (v NullableCreateTenantRequest) Get() *CreateTenantRequest {
	return v.value
}

func (v *NullableCreateTenantRequest) Set(val *CreateTenantRequest) {
	v.value = val
	v.isSet = true
}

func (v NullableCreateTenantRequest) IsSet() bool {
	return v.isSet
}

func (v *NullableCreateTenantRequest) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableCreateTenantRequest(val *CreateTenantRequest) *NullableCreateTenantRequest {
	return &NullableCreateTenantRequest{value: val, isSet: true}
}

func (v NullableCreateTenantRequest) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableCreateTenantRequest) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
