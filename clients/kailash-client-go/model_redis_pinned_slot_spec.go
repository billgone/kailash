package kailashclient

import (
	"bytes"
	"encoding/json"
	"fmt"
)

var _ MappedNullable = &RedisPinnedSlotSpec{}

type RedisPinnedSlotSpec struct {
	CallerApp string `json:"callerApp"`

	CallerRun string    `json:"callerRun"`
	Category  *string   `json:"category,omitempty"`
	Pool      *PoolSpec `json:"pool,omitempty"`

	PrecreateResource    *bool                `json:"precreateResource,omitempty"`
	RequestedCredentials *SlotCredentials     `json:"requestedCredentials,omitempty"`
	Seed                 *RedisPinnedSeedSpec `json:"seed,omitempty"`

	TimeoutSeconds int32 `json:"timeoutSeconds"`

	Version *string `json:"version,omitempty"`
}

type _RedisPinnedSlotSpec RedisPinnedSlotSpec

func NewRedisPinnedSlotSpec(callerApp string, callerRun string, timeoutSeconds int32) *RedisPinnedSlotSpec {
	this := RedisPinnedSlotSpec{}
	this.CallerApp = callerApp
	this.CallerRun = callerRun
	var category string = "redis-pinned"
	this.Category = &category
	this.TimeoutSeconds = timeoutSeconds
	return &this
}

func NewRedisPinnedSlotSpecWithDefaults() *RedisPinnedSlotSpec {
	this := RedisPinnedSlotSpec{}
	var category string = "redis-pinned"
	this.Category = &category
	return &this
}

func (o *RedisPinnedSlotSpec) GetCallerApp() string {
	if o == nil {
		var ret string
		return ret
	}

	return o.CallerApp
}

func (o *RedisPinnedSlotSpec) GetCallerAppOk() (*string, bool) {
	if o == nil {
		return nil, false
	}
	return &o.CallerApp, true
}

func (o *RedisPinnedSlotSpec) SetCallerApp(v string) {
	o.CallerApp = v
}

func (o *RedisPinnedSlotSpec) GetCallerRun() string {
	if o == nil {
		var ret string
		return ret
	}

	return o.CallerRun
}

func (o *RedisPinnedSlotSpec) GetCallerRunOk() (*string, bool) {
	if o == nil {
		return nil, false
	}
	return &o.CallerRun, true
}

func (o *RedisPinnedSlotSpec) SetCallerRun(v string) {
	o.CallerRun = v
}

func (o *RedisPinnedSlotSpec) GetCategory() string {
	if o == nil || IsNil(o.Category) {
		var ret string
		return ret
	}
	return *o.Category
}

func (o *RedisPinnedSlotSpec) GetCategoryOk() (*string, bool) {
	if o == nil || IsNil(o.Category) {
		return nil, false
	}
	return o.Category, true
}

func (o *RedisPinnedSlotSpec) HasCategory() bool {
	if o != nil && !IsNil(o.Category) {
		return true
	}

	return false
}

func (o *RedisPinnedSlotSpec) SetCategory(v string) {
	o.Category = &v
}

func (o *RedisPinnedSlotSpec) GetPool() PoolSpec {
	if o == nil || IsNil(o.Pool) {
		var ret PoolSpec
		return ret
	}
	return *o.Pool
}

func (o *RedisPinnedSlotSpec) GetPoolOk() (*PoolSpec, bool) {
	if o == nil || IsNil(o.Pool) {
		return nil, false
	}
	return o.Pool, true
}

func (o *RedisPinnedSlotSpec) HasPool() bool {
	if o != nil && !IsNil(o.Pool) {
		return true
	}

	return false
}

func (o *RedisPinnedSlotSpec) SetPool(v PoolSpec) {
	o.Pool = &v
}

func (o *RedisPinnedSlotSpec) GetPrecreateResource() bool {
	if o == nil || IsNil(o.PrecreateResource) {
		var ret bool
		return ret
	}
	return *o.PrecreateResource
}

func (o *RedisPinnedSlotSpec) GetPrecreateResourceOk() (*bool, bool) {
	if o == nil || IsNil(o.PrecreateResource) {
		return nil, false
	}
	return o.PrecreateResource, true
}

func (o *RedisPinnedSlotSpec) HasPrecreateResource() bool {
	if o != nil && !IsNil(o.PrecreateResource) {
		return true
	}

	return false
}

func (o *RedisPinnedSlotSpec) SetPrecreateResource(v bool) {
	o.PrecreateResource = &v
}

func (o *RedisPinnedSlotSpec) GetRequestedCredentials() SlotCredentials {
	if o == nil || IsNil(o.RequestedCredentials) {
		var ret SlotCredentials
		return ret
	}
	return *o.RequestedCredentials
}

func (o *RedisPinnedSlotSpec) GetRequestedCredentialsOk() (*SlotCredentials, bool) {
	if o == nil || IsNil(o.RequestedCredentials) {
		return nil, false
	}
	return o.RequestedCredentials, true
}

func (o *RedisPinnedSlotSpec) HasRequestedCredentials() bool {
	if o != nil && !IsNil(o.RequestedCredentials) {
		return true
	}

	return false
}

func (o *RedisPinnedSlotSpec) SetRequestedCredentials(v SlotCredentials) {
	o.RequestedCredentials = &v
}

func (o *RedisPinnedSlotSpec) GetSeed() RedisPinnedSeedSpec {
	if o == nil || IsNil(o.Seed) {
		var ret RedisPinnedSeedSpec
		return ret
	}
	return *o.Seed
}

func (o *RedisPinnedSlotSpec) GetSeedOk() (*RedisPinnedSeedSpec, bool) {
	if o == nil || IsNil(o.Seed) {
		return nil, false
	}
	return o.Seed, true
}

func (o *RedisPinnedSlotSpec) HasSeed() bool {
	if o != nil && !IsNil(o.Seed) {
		return true
	}

	return false
}

func (o *RedisPinnedSlotSpec) SetSeed(v RedisPinnedSeedSpec) {
	o.Seed = &v
}

func (o *RedisPinnedSlotSpec) GetTimeoutSeconds() int32 {
	if o == nil {
		var ret int32
		return ret
	}

	return o.TimeoutSeconds
}

func (o *RedisPinnedSlotSpec) GetTimeoutSecondsOk() (*int32, bool) {
	if o == nil {
		return nil, false
	}
	return &o.TimeoutSeconds, true
}

func (o *RedisPinnedSlotSpec) SetTimeoutSeconds(v int32) {
	o.TimeoutSeconds = v
}

func (o *RedisPinnedSlotSpec) GetVersion() string {
	if o == nil || IsNil(o.Version) {
		var ret string
		return ret
	}
	return *o.Version
}

func (o *RedisPinnedSlotSpec) GetVersionOk() (*string, bool) {
	if o == nil || IsNil(o.Version) {
		return nil, false
	}
	return o.Version, true
}

func (o *RedisPinnedSlotSpec) HasVersion() bool {
	if o != nil && !IsNil(o.Version) {
		return true
	}

	return false
}

func (o *RedisPinnedSlotSpec) SetVersion(v string) {
	o.Version = &v
}

func (o RedisPinnedSlotSpec) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o RedisPinnedSlotSpec) ToMap() (map[string]interface{}, error) {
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
	return toSerialize, nil
}

func (o *RedisPinnedSlotSpec) UnmarshalJSON(data []byte) (err error) {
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

	varRedisPinnedSlotSpec := _RedisPinnedSlotSpec{}

	decoder := json.NewDecoder(bytes.NewReader(data))
	decoder.DisallowUnknownFields()
	err = decoder.Decode(&varRedisPinnedSlotSpec)

	if err != nil {
		return err
	}

	*o = RedisPinnedSlotSpec(varRedisPinnedSlotSpec)

	return err
}

type NullableRedisPinnedSlotSpec struct {
	value *RedisPinnedSlotSpec
	isSet bool
}

func (v NullableRedisPinnedSlotSpec) Get() *RedisPinnedSlotSpec {
	return v.value
}

func (v *NullableRedisPinnedSlotSpec) Set(val *RedisPinnedSlotSpec) {
	v.value = val
	v.isSet = true
}

func (v NullableRedisPinnedSlotSpec) IsSet() bool {
	return v.isSet
}

func (v *NullableRedisPinnedSlotSpec) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableRedisPinnedSlotSpec(val *RedisPinnedSlotSpec) *NullableRedisPinnedSlotSpec {
	return &NullableRedisPinnedSlotSpec{value: val, isSet: true}
}

func (v NullableRedisPinnedSlotSpec) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableRedisPinnedSlotSpec) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
