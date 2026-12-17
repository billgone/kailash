package kailashclient

import (
	"bytes"
	"encoding/json"
	"fmt"
)

var _ MappedNullable = &UpdateTenantRequest{}

type UpdateTenantRequest struct {
	ProviderFallback  bool     `json:"providerFallback"`
	ProviderSlotQuota *int32   `json:"providerSlotQuota,omitempty"`
	SitePriority      []string `json:"sitePriority,omitempty"`
}

type _UpdateTenantRequest UpdateTenantRequest

func NewUpdateTenantRequest(providerFallback bool) *UpdateTenantRequest {
	this := UpdateTenantRequest{}
	this.ProviderFallback = providerFallback
	return &this
}

func NewUpdateTenantRequestWithDefaults() *UpdateTenantRequest {
	this := UpdateTenantRequest{}
	return &this
}

func (o *UpdateTenantRequest) GetProviderFallback() bool {
	if o == nil {
		var ret bool
		return ret
	}

	return o.ProviderFallback
}

func (o *UpdateTenantRequest) GetProviderFallbackOk() (*bool, bool) {
	if o == nil {
		return nil, false
	}
	return &o.ProviderFallback, true
}

func (o *UpdateTenantRequest) SetProviderFallback(v bool) {
	o.ProviderFallback = v
}

func (o *UpdateTenantRequest) GetProviderSlotQuota() int32 {
	if o == nil || IsNil(o.ProviderSlotQuota) {
		var ret int32
		return ret
	}
	return *o.ProviderSlotQuota
}

func (o *UpdateTenantRequest) GetProviderSlotQuotaOk() (*int32, bool) {
	if o == nil || IsNil(o.ProviderSlotQuota) {
		return nil, false
	}
	return o.ProviderSlotQuota, true
}

func (o *UpdateTenantRequest) HasProviderSlotQuota() bool {
	if o != nil && !IsNil(o.ProviderSlotQuota) {
		return true
	}

	return false
}

func (o *UpdateTenantRequest) SetProviderSlotQuota(v int32) {
	o.ProviderSlotQuota = &v
}

func (o *UpdateTenantRequest) GetSitePriority() []string {
	if o == nil || IsNil(o.SitePriority) {
		var ret []string
		return ret
	}
	return o.SitePriority
}

func (o *UpdateTenantRequest) GetSitePriorityOk() ([]string, bool) {
	if o == nil || IsNil(o.SitePriority) {
		return nil, false
	}
	return o.SitePriority, true
}

func (o *UpdateTenantRequest) HasSitePriority() bool {
	if o != nil && !IsNil(o.SitePriority) {
		return true
	}

	return false
}

func (o *UpdateTenantRequest) SetSitePriority(v []string) {
	o.SitePriority = v
}

func (o UpdateTenantRequest) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o UpdateTenantRequest) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	toSerialize["providerFallback"] = o.ProviderFallback
	if !IsNil(o.ProviderSlotQuota) {
		toSerialize["providerSlotQuota"] = o.ProviderSlotQuota
	}
	if !IsNil(o.SitePriority) {
		toSerialize["sitePriority"] = o.SitePriority
	}
	return toSerialize, nil
}

func (o *UpdateTenantRequest) UnmarshalJSON(data []byte) (err error) {
	requiredProperties := []string{
		"providerFallback",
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

	varUpdateTenantRequest := _UpdateTenantRequest{}

	decoder := json.NewDecoder(bytes.NewReader(data))
	decoder.DisallowUnknownFields()
	err = decoder.Decode(&varUpdateTenantRequest)

	if err != nil {
		return err
	}

	*o = UpdateTenantRequest(varUpdateTenantRequest)

	return err
}

type NullableUpdateTenantRequest struct {
	value *UpdateTenantRequest
	isSet bool
}

func (v NullableUpdateTenantRequest) Get() *UpdateTenantRequest {
	return v.value
}

func (v *NullableUpdateTenantRequest) Set(val *UpdateTenantRequest) {
	v.value = val
	v.isSet = true
}

func (v NullableUpdateTenantRequest) IsSet() bool {
	return v.isSet
}

func (v *NullableUpdateTenantRequest) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableUpdateTenantRequest(val *UpdateTenantRequest) *NullableUpdateTenantRequest {
	return &NullableUpdateTenantRequest{value: val, isSet: true}
}

func (v NullableUpdateTenantRequest) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableUpdateTenantRequest) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
