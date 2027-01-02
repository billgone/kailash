package kailashclient

import (
	"bytes"
	"encoding/json"
	"fmt"
)

var _ MappedNullable = &DemoSlotSpec{}

type DemoSlotSpec struct {
	CallerApp string `json:"callerApp"`

	CallerRun string  `json:"callerRun"`
	Category  *string `json:"category,omitempty"`

	Label *string   `json:"label,omitempty"`
	Pool  *PoolSpec `json:"pool,omitempty"`

	PrecreateResource    *bool            `json:"precreateResource,omitempty"`
	RequestedCredentials *SlotCredentials `json:"requestedCredentials,omitempty"`
	Seed                 *DemoSeedSpec    `json:"seed,omitempty"`

	TimeoutSeconds int32 `json:"timeoutSeconds"`

	Version *string `json:"version,omitempty"`
}

type _DemoSlotSpec DemoSlotSpec

func NewDemoSlotSpec(callerApp string, callerRun string, timeoutSeconds int32) *DemoSlotSpec {
	this := DemoSlotSpec{}
	this.CallerApp = callerApp
	this.CallerRun = callerRun
	var category string = "demo"
	this.Category = &category
	this.TimeoutSeconds = timeoutSeconds
	return &this
}

func NewDemoSlotSpecWithDefaults() *DemoSlotSpec {
	this := DemoSlotSpec{}
	var category string = "demo"
	this.Category = &category
	return &this
}

func (o *DemoSlotSpec) GetCallerApp() string {
	if o == nil {
		var ret string
		return ret
	}

	return o.CallerApp
}

func (o *DemoSlotSpec) GetCallerAppOk() (*string, bool) {
	if o == nil {
		return nil, false
	}
	return &o.CallerApp, true
}

func (o *DemoSlotSpec) SetCallerApp(v string) {
	o.CallerApp = v
}

func (o *DemoSlotSpec) GetCallerRun() string {
	if o == nil {
		var ret string
		return ret
	}

	return o.CallerRun
}

func (o *DemoSlotSpec) GetCallerRunOk() (*string, bool) {
	if o == nil {
		return nil, false
	}
	return &o.CallerRun, true
}

func (o *DemoSlotSpec) SetCallerRun(v string) {
	o.CallerRun = v
}

func (o *DemoSlotSpec) GetCategory() string {
	if o == nil || IsNil(o.Category) {
		var ret string
		return ret
	}
	return *o.Category
}

func (o *DemoSlotSpec) GetCategoryOk() (*string, bool) {
	if o == nil || IsNil(o.Category) {
		return nil, false
	}
	return o.Category, true
}

func (o *DemoSlotSpec) HasCategory() bool {
	if o != nil && !IsNil(o.Category) {
		return true
	}

	return false
}

func (o *DemoSlotSpec) SetCategory(v string) {
	o.Category = &v
}

func (o *DemoSlotSpec) GetLabel() string {
	if o == nil || IsNil(o.Label) {
		var ret string
		return ret
	}
	return *o.Label
}

func (o *DemoSlotSpec) GetLabelOk() (*string, bool) {
	if o == nil || IsNil(o.Label) {
		return nil, false
	}
	return o.Label, true
}

func (o *DemoSlotSpec) HasLabel() bool {
	if o != nil && !IsNil(o.Label) {
		return true
	}

	return false
}

func (o *DemoSlotSpec) SetLabel(v string) {
	o.Label = &v
}

func (o *DemoSlotSpec) GetPool() PoolSpec {
	if o == nil || IsNil(o.Pool) {
		var ret PoolSpec
		return ret
	}
	return *o.Pool
}

func (o *DemoSlotSpec) GetPoolOk() (*PoolSpec, bool) {
	if o == nil || IsNil(o.Pool) {
		return nil, false
	}
	return o.Pool, true
}

func (o *DemoSlotSpec) HasPool() bool {
	if o != nil && !IsNil(o.Pool) {
		return true
	}

	return false
}

func (o *DemoSlotSpec) SetPool(v PoolSpec) {
	o.Pool = &v
}

func (o *DemoSlotSpec) GetPrecreateResource() bool {
	if o == nil || IsNil(o.PrecreateResource) {
		var ret bool
		return ret
	}
	return *o.PrecreateResource
}

func (o *DemoSlotSpec) GetPrecreateResourceOk() (*bool, bool) {
	if o == nil || IsNil(o.PrecreateResource) {
		return nil, false
	}
	return o.PrecreateResource, true
}

func (o *DemoSlotSpec) HasPrecreateResource() bool {
	if o != nil && !IsNil(o.PrecreateResource) {
		return true
	}

	return false
}

func (o *DemoSlotSpec) SetPrecreateResource(v bool) {
	o.PrecreateResource = &v
}

func (o *DemoSlotSpec) GetRequestedCredentials() SlotCredentials {
	if o == nil || IsNil(o.RequestedCredentials) {
		var ret SlotCredentials
		return ret
	}
	return *o.RequestedCredentials
}

func (o *DemoSlotSpec) GetRequestedCredentialsOk() (*SlotCredentials, bool) {
	if o == nil || IsNil(o.RequestedCredentials) {
		return nil, false
	}
	return o.RequestedCredentials, true
}

func (o *DemoSlotSpec) HasRequestedCredentials() bool {
	if o != nil && !IsNil(o.RequestedCredentials) {
		return true
	}

	return false
}

func (o *DemoSlotSpec) SetRequestedCredentials(v SlotCredentials) {
	o.RequestedCredentials = &v
}

func (o *DemoSlotSpec) GetSeed() DemoSeedSpec {
	if o == nil || IsNil(o.Seed) {
		var ret DemoSeedSpec
		return ret
	}
	return *o.Seed
}

func (o *DemoSlotSpec) GetSeedOk() (*DemoSeedSpec, bool) {
	if o == nil || IsNil(o.Seed) {
		return nil, false
	}
	return o.Seed, true
}

func (o *DemoSlotSpec) HasSeed() bool {
	if o != nil && !IsNil(o.Seed) {
		return true
	}

	return false
}

func (o *DemoSlotSpec) SetSeed(v DemoSeedSpec) {
	o.Seed = &v
}

func (o *DemoSlotSpec) GetTimeoutSeconds() int32 {
	if o == nil {
		var ret int32
		return ret
	}

	return o.TimeoutSeconds
}

func (o *DemoSlotSpec) GetTimeoutSecondsOk() (*int32, bool) {
	if o == nil {
		return nil, false
	}
	return &o.TimeoutSeconds, true
}

func (o *DemoSlotSpec) SetTimeoutSeconds(v int32) {
	o.TimeoutSeconds = v
}

func (o *DemoSlotSpec) GetVersion() string {
	if o == nil || IsNil(o.Version) {
		var ret string
		return ret
	}
	return *o.Version
}

func (o *DemoSlotSpec) GetVersionOk() (*string, bool) {
	if o == nil || IsNil(o.Version) {
		return nil, false
	}
	return o.Version, true
}

func (o *DemoSlotSpec) HasVersion() bool {
	if o != nil && !IsNil(o.Version) {
		return true
	}

	return false
}

func (o *DemoSlotSpec) SetVersion(v string) {
	o.Version = &v
}

func (o DemoSlotSpec) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o DemoSlotSpec) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	toSerialize["callerApp"] = o.CallerApp
	toSerialize["callerRun"] = o.CallerRun
	if !IsNil(o.Category) {
		toSerialize["category"] = o.Category
	}
	if !IsNil(o.Label) {
		toSerialize["label"] = o.Label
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
	if !IsNil(o.Seed) {
		toSerialize["seed"] = o.Seed
	}
	toSerialize["timeoutSeconds"] = o.TimeoutSeconds
	if !IsNil(o.Version) {
		toSerialize["version"] = o.Version
	}
	return toSerialize, nil
}

func (o *DemoSlotSpec) UnmarshalJSON(data []byte) (err error) {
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

	varDemoSlotSpec := _DemoSlotSpec{}

	decoder := json.NewDecoder(bytes.NewReader(data))
	decoder.DisallowUnknownFields()
	err = decoder.Decode(&varDemoSlotSpec)

	if err != nil {
		return err
	}

	*o = DemoSlotSpec(varDemoSlotSpec)

	return err
}

type NullableDemoSlotSpec struct {
	value *DemoSlotSpec
	isSet bool
}

func (v NullableDemoSlotSpec) Get() *DemoSlotSpec {
	return v.value
}

func (v *NullableDemoSlotSpec) Set(val *DemoSlotSpec) {
	v.value = val
	v.isSet = true
}

func (v NullableDemoSlotSpec) IsSet() bool {
	return v.isSet
}

func (v *NullableDemoSlotSpec) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableDemoSlotSpec(val *DemoSlotSpec) *NullableDemoSlotSpec {
	return &NullableDemoSlotSpec{value: val, isSet: true}
}

func (v NullableDemoSlotSpec) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableDemoSlotSpec) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
