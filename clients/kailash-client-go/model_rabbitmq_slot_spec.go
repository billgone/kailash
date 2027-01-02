package kailashclient

import (
	"bytes"
	"encoding/json"
	"fmt"
)

var _ MappedNullable = &RabbitmqSlotSpec{}

type RabbitmqSlotSpec struct {
	CallerApp string `json:"callerApp"`

	CallerRun string    `json:"callerRun"`
	Category  *string   `json:"category,omitempty"`
	Pool      *PoolSpec `json:"pool,omitempty"`

	PrecreateResource    *bool             `json:"precreateResource,omitempty"`
	RequestedCredentials *SlotCredentials  `json:"requestedCredentials,omitempty"`
	Seed                 *RabbitmqSeedSpec `json:"seed,omitempty"`

	TimeoutSeconds int32 `json:"timeoutSeconds"`

	Version *string `json:"version,omitempty"`

	VhostName *string `json:"vhostName,omitempty"`
}

type _RabbitmqSlotSpec RabbitmqSlotSpec

func NewRabbitmqSlotSpec(callerApp string, callerRun string, timeoutSeconds int32) *RabbitmqSlotSpec {
	this := RabbitmqSlotSpec{}
	this.CallerApp = callerApp
	this.CallerRun = callerRun
	var category string = "rabbitmq"
	this.Category = &category
	this.TimeoutSeconds = timeoutSeconds
	return &this
}

func NewRabbitmqSlotSpecWithDefaults() *RabbitmqSlotSpec {
	this := RabbitmqSlotSpec{}
	var category string = "rabbitmq"
	this.Category = &category
	return &this
}

func (o *RabbitmqSlotSpec) GetCallerApp() string {
	if o == nil {
		var ret string
		return ret
	}

	return o.CallerApp
}

func (o *RabbitmqSlotSpec) GetCallerAppOk() (*string, bool) {
	if o == nil {
		return nil, false
	}
	return &o.CallerApp, true
}

func (o *RabbitmqSlotSpec) SetCallerApp(v string) {
	o.CallerApp = v
}

func (o *RabbitmqSlotSpec) GetCallerRun() string {
	if o == nil {
		var ret string
		return ret
	}

	return o.CallerRun
}

func (o *RabbitmqSlotSpec) GetCallerRunOk() (*string, bool) {
	if o == nil {
		return nil, false
	}
	return &o.CallerRun, true
}

func (o *RabbitmqSlotSpec) SetCallerRun(v string) {
	o.CallerRun = v
}

func (o *RabbitmqSlotSpec) GetCategory() string {
	if o == nil || IsNil(o.Category) {
		var ret string
		return ret
	}
	return *o.Category
}

func (o *RabbitmqSlotSpec) GetCategoryOk() (*string, bool) {
	if o == nil || IsNil(o.Category) {
		return nil, false
	}
	return o.Category, true
}

func (o *RabbitmqSlotSpec) HasCategory() bool {
	if o != nil && !IsNil(o.Category) {
		return true
	}

	return false
}

func (o *RabbitmqSlotSpec) SetCategory(v string) {
	o.Category = &v
}

func (o *RabbitmqSlotSpec) GetPool() PoolSpec {
	if o == nil || IsNil(o.Pool) {
		var ret PoolSpec
		return ret
	}
	return *o.Pool
}

func (o *RabbitmqSlotSpec) GetPoolOk() (*PoolSpec, bool) {
	if o == nil || IsNil(o.Pool) {
		return nil, false
	}
	return o.Pool, true
}

func (o *RabbitmqSlotSpec) HasPool() bool {
	if o != nil && !IsNil(o.Pool) {
		return true
	}

	return false
}

func (o *RabbitmqSlotSpec) SetPool(v PoolSpec) {
	o.Pool = &v
}

func (o *RabbitmqSlotSpec) GetPrecreateResource() bool {
	if o == nil || IsNil(o.PrecreateResource) {
		var ret bool
		return ret
	}
	return *o.PrecreateResource
}

func (o *RabbitmqSlotSpec) GetPrecreateResourceOk() (*bool, bool) {
	if o == nil || IsNil(o.PrecreateResource) {
		return nil, false
	}
	return o.PrecreateResource, true
}

func (o *RabbitmqSlotSpec) HasPrecreateResource() bool {
	if o != nil && !IsNil(o.PrecreateResource) {
		return true
	}

	return false
}

func (o *RabbitmqSlotSpec) SetPrecreateResource(v bool) {
	o.PrecreateResource = &v
}

func (o *RabbitmqSlotSpec) GetRequestedCredentials() SlotCredentials {
	if o == nil || IsNil(o.RequestedCredentials) {
		var ret SlotCredentials
		return ret
	}
	return *o.RequestedCredentials
}

func (o *RabbitmqSlotSpec) GetRequestedCredentialsOk() (*SlotCredentials, bool) {
	if o == nil || IsNil(o.RequestedCredentials) {
		return nil, false
	}
	return o.RequestedCredentials, true
}

func (o *RabbitmqSlotSpec) HasRequestedCredentials() bool {
	if o != nil && !IsNil(o.RequestedCredentials) {
		return true
	}

	return false
}

func (o *RabbitmqSlotSpec) SetRequestedCredentials(v SlotCredentials) {
	o.RequestedCredentials = &v
}

func (o *RabbitmqSlotSpec) GetSeed() RabbitmqSeedSpec {
	if o == nil || IsNil(o.Seed) {
		var ret RabbitmqSeedSpec
		return ret
	}
	return *o.Seed
}

func (o *RabbitmqSlotSpec) GetSeedOk() (*RabbitmqSeedSpec, bool) {
	if o == nil || IsNil(o.Seed) {
		return nil, false
	}
	return o.Seed, true
}

func (o *RabbitmqSlotSpec) HasSeed() bool {
	if o != nil && !IsNil(o.Seed) {
		return true
	}

	return false
}

func (o *RabbitmqSlotSpec) SetSeed(v RabbitmqSeedSpec) {
	o.Seed = &v
}

func (o *RabbitmqSlotSpec) GetTimeoutSeconds() int32 {
	if o == nil {
		var ret int32
		return ret
	}

	return o.TimeoutSeconds
}

func (o *RabbitmqSlotSpec) GetTimeoutSecondsOk() (*int32, bool) {
	if o == nil {
		return nil, false
	}
	return &o.TimeoutSeconds, true
}

func (o *RabbitmqSlotSpec) SetTimeoutSeconds(v int32) {
	o.TimeoutSeconds = v
}

func (o *RabbitmqSlotSpec) GetVersion() string {
	if o == nil || IsNil(o.Version) {
		var ret string
		return ret
	}
	return *o.Version
}

func (o *RabbitmqSlotSpec) GetVersionOk() (*string, bool) {
	if o == nil || IsNil(o.Version) {
		return nil, false
	}
	return o.Version, true
}

func (o *RabbitmqSlotSpec) HasVersion() bool {
	if o != nil && !IsNil(o.Version) {
		return true
	}

	return false
}

func (o *RabbitmqSlotSpec) SetVersion(v string) {
	o.Version = &v
}

func (o *RabbitmqSlotSpec) GetVhostName() string {
	if o == nil || IsNil(o.VhostName) {
		var ret string
		return ret
	}
	return *o.VhostName
}

func (o *RabbitmqSlotSpec) GetVhostNameOk() (*string, bool) {
	if o == nil || IsNil(o.VhostName) {
		return nil, false
	}
	return o.VhostName, true
}

func (o *RabbitmqSlotSpec) HasVhostName() bool {
	if o != nil && !IsNil(o.VhostName) {
		return true
	}

	return false
}

func (o *RabbitmqSlotSpec) SetVhostName(v string) {
	o.VhostName = &v
}

func (o RabbitmqSlotSpec) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o RabbitmqSlotSpec) ToMap() (map[string]interface{}, error) {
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
	if !IsNil(o.Seed) {
		toSerialize["seed"] = o.Seed
	}
	toSerialize["timeoutSeconds"] = o.TimeoutSeconds
	if !IsNil(o.Version) {
		toSerialize["version"] = o.Version
	}
	if !IsNil(o.VhostName) {
		toSerialize["vhostName"] = o.VhostName
	}
	return toSerialize, nil
}

func (o *RabbitmqSlotSpec) UnmarshalJSON(data []byte) (err error) {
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

	varRabbitmqSlotSpec := _RabbitmqSlotSpec{}

	decoder := json.NewDecoder(bytes.NewReader(data))
	decoder.DisallowUnknownFields()
	err = decoder.Decode(&varRabbitmqSlotSpec)

	if err != nil {
		return err
	}

	*o = RabbitmqSlotSpec(varRabbitmqSlotSpec)

	return err
}

type NullableRabbitmqSlotSpec struct {
	value *RabbitmqSlotSpec
	isSet bool
}

func (v NullableRabbitmqSlotSpec) Get() *RabbitmqSlotSpec {
	return v.value
}

func (v *NullableRabbitmqSlotSpec) Set(val *RabbitmqSlotSpec) {
	v.value = val
	v.isSet = true
}

func (v NullableRabbitmqSlotSpec) IsSet() bool {
	return v.isSet
}

func (v *NullableRabbitmqSlotSpec) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableRabbitmqSlotSpec(val *RabbitmqSlotSpec) *NullableRabbitmqSlotSpec {
	return &NullableRabbitmqSlotSpec{value: val, isSet: true}
}

func (v NullableRabbitmqSlotSpec) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableRabbitmqSlotSpec) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
