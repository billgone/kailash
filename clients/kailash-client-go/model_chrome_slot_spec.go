package kailashclient

import (
	"bytes"
	"encoding/json"
	"fmt"
)

var _ MappedNullable = &ChromeSlotSpec{}

type ChromeSlotSpec struct {
	CallerApp string `json:"callerApp"`

	CallerRun string    `json:"callerRun"`
	Category  *string   `json:"category,omitempty"`
	Pool      *PoolSpec `json:"pool,omitempty"`

	PrecreateResource *bool `json:"precreateResource,omitempty"`

	ProxyPort            *int32           `json:"proxyPort,omitempty"`
	RequestedCredentials *SlotCredentials `json:"requestedCredentials,omitempty"`

	TimeoutSeconds int32 `json:"timeoutSeconds"`

	Version *string `json:"version,omitempty"`
}

type _ChromeSlotSpec ChromeSlotSpec

func NewChromeSlotSpec(callerApp string, callerRun string, timeoutSeconds int32) *ChromeSlotSpec {
	this := ChromeSlotSpec{}
	this.CallerApp = callerApp
	this.CallerRun = callerRun
	var category string = "chrome"
	this.Category = &category
	this.TimeoutSeconds = timeoutSeconds
	return &this
}

func NewChromeSlotSpecWithDefaults() *ChromeSlotSpec {
	this := ChromeSlotSpec{}
	var category string = "chrome"
	this.Category = &category
	return &this
}

func (o *ChromeSlotSpec) GetCallerApp() string {
	if o == nil {
		var ret string
		return ret
	}

	return o.CallerApp
}

func (o *ChromeSlotSpec) GetCallerAppOk() (*string, bool) {
	if o == nil {
		return nil, false
	}
	return &o.CallerApp, true
}

func (o *ChromeSlotSpec) SetCallerApp(v string) {
	o.CallerApp = v
}

func (o *ChromeSlotSpec) GetCallerRun() string {
	if o == nil {
		var ret string
		return ret
	}

	return o.CallerRun
}

func (o *ChromeSlotSpec) GetCallerRunOk() (*string, bool) {
	if o == nil {
		return nil, false
	}
	return &o.CallerRun, true
}

func (o *ChromeSlotSpec) SetCallerRun(v string) {
	o.CallerRun = v
}

func (o *ChromeSlotSpec) GetCategory() string {
	if o == nil || IsNil(o.Category) {
		var ret string
		return ret
	}
	return *o.Category
}

func (o *ChromeSlotSpec) GetCategoryOk() (*string, bool) {
	if o == nil || IsNil(o.Category) {
		return nil, false
	}
	return o.Category, true
}

func (o *ChromeSlotSpec) HasCategory() bool {
	if o != nil && !IsNil(o.Category) {
		return true
	}

	return false
}

func (o *ChromeSlotSpec) SetCategory(v string) {
	o.Category = &v
}

func (o *ChromeSlotSpec) GetPool() PoolSpec {
	if o == nil || IsNil(o.Pool) {
		var ret PoolSpec
		return ret
	}
	return *o.Pool
}

func (o *ChromeSlotSpec) GetPoolOk() (*PoolSpec, bool) {
	if o == nil || IsNil(o.Pool) {
		return nil, false
	}
	return o.Pool, true
}

func (o *ChromeSlotSpec) HasPool() bool {
	if o != nil && !IsNil(o.Pool) {
		return true
	}

	return false
}

func (o *ChromeSlotSpec) SetPool(v PoolSpec) {
	o.Pool = &v
}

func (o *ChromeSlotSpec) GetPrecreateResource() bool {
	if o == nil || IsNil(o.PrecreateResource) {
		var ret bool
		return ret
	}
	return *o.PrecreateResource
}

func (o *ChromeSlotSpec) GetPrecreateResourceOk() (*bool, bool) {
	if o == nil || IsNil(o.PrecreateResource) {
		return nil, false
	}
	return o.PrecreateResource, true
}

func (o *ChromeSlotSpec) HasPrecreateResource() bool {
	if o != nil && !IsNil(o.PrecreateResource) {
		return true
	}

	return false
}

func (o *ChromeSlotSpec) SetPrecreateResource(v bool) {
	o.PrecreateResource = &v
}

func (o *ChromeSlotSpec) GetProxyPort() int32 {
	if o == nil || IsNil(o.ProxyPort) {
		var ret int32
		return ret
	}
	return *o.ProxyPort
}

func (o *ChromeSlotSpec) GetProxyPortOk() (*int32, bool) {
	if o == nil || IsNil(o.ProxyPort) {
		return nil, false
	}
	return o.ProxyPort, true
}

func (o *ChromeSlotSpec) HasProxyPort() bool {
	if o != nil && !IsNil(o.ProxyPort) {
		return true
	}

	return false
}

func (o *ChromeSlotSpec) SetProxyPort(v int32) {
	o.ProxyPort = &v
}

func (o *ChromeSlotSpec) GetRequestedCredentials() SlotCredentials {
	if o == nil || IsNil(o.RequestedCredentials) {
		var ret SlotCredentials
		return ret
	}
	return *o.RequestedCredentials
}

func (o *ChromeSlotSpec) GetRequestedCredentialsOk() (*SlotCredentials, bool) {
	if o == nil || IsNil(o.RequestedCredentials) {
		return nil, false
	}
	return o.RequestedCredentials, true
}

func (o *ChromeSlotSpec) HasRequestedCredentials() bool {
	if o != nil && !IsNil(o.RequestedCredentials) {
		return true
	}

	return false
}

func (o *ChromeSlotSpec) SetRequestedCredentials(v SlotCredentials) {
	o.RequestedCredentials = &v
}

func (o *ChromeSlotSpec) GetTimeoutSeconds() int32 {
	if o == nil {
		var ret int32
		return ret
	}

	return o.TimeoutSeconds
}

func (o *ChromeSlotSpec) GetTimeoutSecondsOk() (*int32, bool) {
	if o == nil {
		return nil, false
	}
	return &o.TimeoutSeconds, true
}

func (o *ChromeSlotSpec) SetTimeoutSeconds(v int32) {
	o.TimeoutSeconds = v
}

func (o *ChromeSlotSpec) GetVersion() string {
	if o == nil || IsNil(o.Version) {
		var ret string
		return ret
	}
	return *o.Version
}

func (o *ChromeSlotSpec) GetVersionOk() (*string, bool) {
	if o == nil || IsNil(o.Version) {
		return nil, false
	}
	return o.Version, true
}

func (o *ChromeSlotSpec) HasVersion() bool {
	if o != nil && !IsNil(o.Version) {
		return true
	}

	return false
}

func (o *ChromeSlotSpec) SetVersion(v string) {
	o.Version = &v
}

func (o ChromeSlotSpec) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o ChromeSlotSpec) ToMap() (map[string]interface{}, error) {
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
	if !IsNil(o.ProxyPort) {
		toSerialize["proxyPort"] = o.ProxyPort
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

func (o *ChromeSlotSpec) UnmarshalJSON(data []byte) (err error) {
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

	varChromeSlotSpec := _ChromeSlotSpec{}

	decoder := json.NewDecoder(bytes.NewReader(data))
	decoder.DisallowUnknownFields()
	err = decoder.Decode(&varChromeSlotSpec)

	if err != nil {
		return err
	}

	*o = ChromeSlotSpec(varChromeSlotSpec)

	return err
}

type NullableChromeSlotSpec struct {
	value *ChromeSlotSpec
	isSet bool
}

func (v NullableChromeSlotSpec) Get() *ChromeSlotSpec {
	return v.value
}

func (v *NullableChromeSlotSpec) Set(val *ChromeSlotSpec) {
	v.value = val
	v.isSet = true
}

func (v NullableChromeSlotSpec) IsSet() bool {
	return v.isSet
}

func (v *NullableChromeSlotSpec) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableChromeSlotSpec(val *ChromeSlotSpec) *NullableChromeSlotSpec {
	return &NullableChromeSlotSpec{value: val, isSet: true}
}

func (v NullableChromeSlotSpec) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableChromeSlotSpec) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
