package kailashclient

import (
	"bytes"
	"encoding/json"
	"fmt"
)

var _ MappedNullable = &HatchetSlotSpec{}

type HatchetSlotSpec struct {
	CallerApp string `json:"callerApp"`

	CallerRun string    `json:"callerRun"`
	Category  *string   `json:"category,omitempty"`
	Pool      *PoolSpec `json:"pool,omitempty"`

	PrecreateResource    *bool            `json:"precreateResource,omitempty"`
	RequestedCredentials *SlotCredentials `json:"requestedCredentials,omitempty"`

	TimeoutSeconds int32 `json:"timeoutSeconds"`

	Version *string `json:"version,omitempty"`
}

type _HatchetSlotSpec HatchetSlotSpec

func NewHatchetSlotSpec(callerApp string, callerRun string, timeoutSeconds int32) *HatchetSlotSpec {
	this := HatchetSlotSpec{}
	this.CallerApp = callerApp
	this.CallerRun = callerRun
	var category string = "hatchet"
	this.Category = &category
	this.TimeoutSeconds = timeoutSeconds
	return &this
}

func NewHatchetSlotSpecWithDefaults() *HatchetSlotSpec {
	this := HatchetSlotSpec{}
	var category string = "hatchet"
	this.Category = &category
	return &this
}

func (o *HatchetSlotSpec) GetCallerApp() string {
	if o == nil {
		var ret string
		return ret
	}

	return o.CallerApp
}

func (o *HatchetSlotSpec) GetCallerAppOk() (*string, bool) {
	if o == nil {
		return nil, false
	}
	return &o.CallerApp, true
}

func (o *HatchetSlotSpec) SetCallerApp(v string) {
	o.CallerApp = v
}

func (o *HatchetSlotSpec) GetCallerRun() string {
	if o == nil {
		var ret string
		return ret
	}

	return o.CallerRun
}

func (o *HatchetSlotSpec) GetCallerRunOk() (*string, bool) {
	if o == nil {
		return nil, false
	}
	return &o.CallerRun, true
}

func (o *HatchetSlotSpec) SetCallerRun(v string) {
	o.CallerRun = v
}

func (o *HatchetSlotSpec) GetCategory() string {
	if o == nil || IsNil(o.Category) {
		var ret string
		return ret
	}
	return *o.Category
}

func (o *HatchetSlotSpec) GetCategoryOk() (*string, bool) {
	if o == nil || IsNil(o.Category) {
		return nil, false
	}
	return o.Category, true
}

func (o *HatchetSlotSpec) HasCategory() bool {
	if o != nil && !IsNil(o.Category) {
		return true
	}

	return false
}

func (o *HatchetSlotSpec) SetCategory(v string) {
	o.Category = &v
}

func (o *HatchetSlotSpec) GetPool() PoolSpec {
	if o == nil || IsNil(o.Pool) {
		var ret PoolSpec
		return ret
	}
	return *o.Pool
}

func (o *HatchetSlotSpec) GetPoolOk() (*PoolSpec, bool) {
	if o == nil || IsNil(o.Pool) {
		return nil, false
	}
	return o.Pool, true
}

func (o *HatchetSlotSpec) HasPool() bool {
	if o != nil && !IsNil(o.Pool) {
		return true
	}

	return false
}

func (o *HatchetSlotSpec) SetPool(v PoolSpec) {
	o.Pool = &v
}

func (o *HatchetSlotSpec) GetPrecreateResource() bool {
	if o == nil || IsNil(o.PrecreateResource) {
		var ret bool
		return ret
	}
	return *o.PrecreateResource
}

func (o *HatchetSlotSpec) GetPrecreateResourceOk() (*bool, bool) {
	if o == nil || IsNil(o.PrecreateResource) {
		return nil, false
	}
	return o.PrecreateResource, true
}

func (o *HatchetSlotSpec) HasPrecreateResource() bool {
	if o != nil && !IsNil(o.PrecreateResource) {
		return true
	}

	return false
}

func (o *HatchetSlotSpec) SetPrecreateResource(v bool) {
	o.PrecreateResource = &v
}

func (o *HatchetSlotSpec) GetRequestedCredentials() SlotCredentials {
	if o == nil || IsNil(o.RequestedCredentials) {
		var ret SlotCredentials
		return ret
	}
	return *o.RequestedCredentials
}

func (o *HatchetSlotSpec) GetRequestedCredentialsOk() (*SlotCredentials, bool) {
	if o == nil || IsNil(o.RequestedCredentials) {
		return nil, false
	}
	return o.RequestedCredentials, true
}

func (o *HatchetSlotSpec) HasRequestedCredentials() bool {
	if o != nil && !IsNil(o.RequestedCredentials) {
		return true
	}

	return false
}

func (o *HatchetSlotSpec) SetRequestedCredentials(v SlotCredentials) {
	o.RequestedCredentials = &v
}

func (o *HatchetSlotSpec) GetTimeoutSeconds() int32 {
	if o == nil {
		var ret int32
		return ret
	}

	return o.TimeoutSeconds
}

func (o *HatchetSlotSpec) GetTimeoutSecondsOk() (*int32, bool) {
	if o == nil {
		return nil, false
	}
	return &o.TimeoutSeconds, true
}

func (o *HatchetSlotSpec) SetTimeoutSeconds(v int32) {
	o.TimeoutSeconds = v
}

func (o *HatchetSlotSpec) GetVersion() string {
	if o == nil || IsNil(o.Version) {
		var ret string
		return ret
	}
	return *o.Version
}

func (o *HatchetSlotSpec) GetVersionOk() (*string, bool) {
	if o == nil || IsNil(o.Version) {
		return nil, false
	}
	return o.Version, true
}

func (o *HatchetSlotSpec) HasVersion() bool {
	if o != nil && !IsNil(o.Version) {
		return true
	}

	return false
}

func (o *HatchetSlotSpec) SetVersion(v string) {
	o.Version = &v
}

func (o HatchetSlotSpec) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o HatchetSlotSpec) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	toSerialize["callerApp"] = o.CallerApp
	toSerialize["callerRun"] = o.CallerRun
	if !IsNil(o.Category) {
		toSerialize["category"] = o.Category
	}
	if !IsNil(o.Pool) {
		toSerialize["pool"] = o.Pool
	}
	if !IsNil(o.PrecreateResource) {
		toSerialize["precreateResource"] = o.PrecreateResource
	}
	if !IsNil(o.RequestedCredentials) {
		toSerialize["requestedCredentials"] = o.RequestedCredentials
	}
	toSerialize["timeoutSeconds"] = o.TimeoutSeconds
	if !IsNil(o.Version) {
		toSerialize["version"] = o.Version
	}
	return toSerialize, nil
}

func (o *HatchetSlotSpec) UnmarshalJSON(data []byte) (err error) {
	requiredProperties := []string{
		"callerApp",
		"callerRun",
		"timeoutSeconds",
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

	varHatchetSlotSpec := _HatchetSlotSpec{}

	decoder := json.NewDecoder(bytes.NewReader(data))
	decoder.DisallowUnknownFields()
	err = decoder.Decode(&varHatchetSlotSpec)

	if err != nil {
		return err
	}

	*o = HatchetSlotSpec(varHatchetSlotSpec)

	return err
}

type NullableHatchetSlotSpec struct {
	value *HatchetSlotSpec
	isSet bool
}

func (v NullableHatchetSlotSpec) Get() *HatchetSlotSpec {
	return v.value
}

func (v *NullableHatchetSlotSpec) Set(val *HatchetSlotSpec) {
	v.value = val
	v.isSet = true
}

func (v NullableHatchetSlotSpec) IsSet() bool {
	return v.isSet
}

func (v *NullableHatchetSlotSpec) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableHatchetSlotSpec(val *HatchetSlotSpec) *NullableHatchetSlotSpec {
	return &NullableHatchetSlotSpec{value: val, isSet: true}
}

func (v NullableHatchetSlotSpec) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableHatchetSlotSpec) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
