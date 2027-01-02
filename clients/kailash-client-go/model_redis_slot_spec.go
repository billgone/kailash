package kailashclient

import (
	"bytes"
	"encoding/json"
	"fmt"
)

var _ MappedNullable = &RedisSlotSpec{}

type RedisSlotSpec struct {
	CallerApp string `json:"callerApp"`

	CallerRun string    `json:"callerRun"`
	Category  *string   `json:"category,omitempty"`
	Pool      *PoolSpec `json:"pool,omitempty"`

	PrecreateResource    *bool            `json:"precreateResource,omitempty"`
	RequestedCredentials *SlotCredentials `json:"requestedCredentials,omitempty"`
	Seed                 *RedisSeedSpec   `json:"seed,omitempty"`

	TimeoutSeconds int32 `json:"timeoutSeconds"`

	Version *string `json:"version,omitempty"`
}

type _RedisSlotSpec RedisSlotSpec

func NewRedisSlotSpec(callerApp string, callerRun string, timeoutSeconds int32) *RedisSlotSpec {
	this := RedisSlotSpec{}
	this.CallerApp = callerApp
	this.CallerRun = callerRun
	var category string = "redis"
	this.Category = &category
	this.TimeoutSeconds = timeoutSeconds
	return &this
}

func NewRedisSlotSpecWithDefaults() *RedisSlotSpec {
	this := RedisSlotSpec{}
	var category string = "redis"
	this.Category = &category
	return &this
}

func (o *RedisSlotSpec) GetCallerApp() string {
	if o == nil {
		var ret string
		return ret
	}

	return o.CallerApp
}

func (o *RedisSlotSpec) GetCallerAppOk() (*string, bool) {
	if o == nil {
		return nil, false
	}
	return &o.CallerApp, true
}

func (o *RedisSlotSpec) SetCallerApp(v string) {
	o.CallerApp = v
}

func (o *RedisSlotSpec) GetCallerRun() string {
	if o == nil {
		var ret string
		return ret
	}

	return o.CallerRun
}

func (o *RedisSlotSpec) GetCallerRunOk() (*string, bool) {
	if o == nil {
		return nil, false
	}
	return &o.CallerRun, true
}

func (o *RedisSlotSpec) SetCallerRun(v string) {
	o.CallerRun = v
}

func (o *RedisSlotSpec) GetCategory() string {
	if o == nil || IsNil(o.Category) {
		var ret string
		return ret
	}
	return *o.Category
}

func (o *RedisSlotSpec) GetCategoryOk() (*string, bool) {
	if o == nil || IsNil(o.Category) {
		return nil, false
	}
	return o.Category, true
}

func (o *RedisSlotSpec) HasCategory() bool {
	if o != nil && !IsNil(o.Category) {
		return true
	}

	return false
}

func (o *RedisSlotSpec) SetCategory(v string) {
	o.Category = &v
}

func (o *RedisSlotSpec) GetPool() PoolSpec {
	if o == nil || IsNil(o.Pool) {
		var ret PoolSpec
		return ret
	}
	return *o.Pool
}

func (o *RedisSlotSpec) GetPoolOk() (*PoolSpec, bool) {
	if o == nil || IsNil(o.Pool) {
		return nil, false
	}
	return o.Pool, true
}

func (o *RedisSlotSpec) HasPool() bool {
	if o != nil && !IsNil(o.Pool) {
		return true
	}

	return false
}

func (o *RedisSlotSpec) SetPool(v PoolSpec) {
	o.Pool = &v
}

func (o *RedisSlotSpec) GetPrecreateResource() bool {
	if o == nil || IsNil(o.PrecreateResource) {
		var ret bool
		return ret
	}
	return *o.PrecreateResource
}

func (o *RedisSlotSpec) GetPrecreateResourceOk() (*bool, bool) {
	if o == nil || IsNil(o.PrecreateResource) {
		return nil, false
	}
	return o.PrecreateResource, true
}

func (o *RedisSlotSpec) HasPrecreateResource() bool {
	if o != nil && !IsNil(o.PrecreateResource) {
		return true
	}

	return false
}

func (o *RedisSlotSpec) SetPrecreateResource(v bool) {
	o.PrecreateResource = &v
}

func (o *RedisSlotSpec) GetRequestedCredentials() SlotCredentials {
	if o == nil || IsNil(o.RequestedCredentials) {
		var ret SlotCredentials
		return ret
	}
	return *o.RequestedCredentials
}

func (o *RedisSlotSpec) GetRequestedCredentialsOk() (*SlotCredentials, bool) {
	if o == nil || IsNil(o.RequestedCredentials) {
		return nil, false
	}
	return o.RequestedCredentials, true
}

func (o *RedisSlotSpec) HasRequestedCredentials() bool {
	if o != nil && !IsNil(o.RequestedCredentials) {
		return true
	}

	return false
}

func (o *RedisSlotSpec) SetRequestedCredentials(v SlotCredentials) {
	o.RequestedCredentials = &v
}

func (o *RedisSlotSpec) GetSeed() RedisSeedSpec {
	if o == nil || IsNil(o.Seed) {
		var ret RedisSeedSpec
		return ret
	}
	return *o.Seed
}

func (o *RedisSlotSpec) GetSeedOk() (*RedisSeedSpec, bool) {
	if o == nil || IsNil(o.Seed) {
		return nil, false
	}
	return o.Seed, true
}

func (o *RedisSlotSpec) HasSeed() bool {
	if o != nil && !IsNil(o.Seed) {
		return true
	}

	return false
}

func (o *RedisSlotSpec) SetSeed(v RedisSeedSpec) {
	o.Seed = &v
}

func (o *RedisSlotSpec) GetTimeoutSeconds() int32 {
	if o == nil {
		var ret int32
		return ret
	}

	return o.TimeoutSeconds
}

func (o *RedisSlotSpec) GetTimeoutSecondsOk() (*int32, bool) {
	if o == nil {
		return nil, false
	}
	return &o.TimeoutSeconds, true
}

func (o *RedisSlotSpec) SetTimeoutSeconds(v int32) {
	o.TimeoutSeconds = v
}

func (o *RedisSlotSpec) GetVersion() string {
	if o == nil || IsNil(o.Version) {
		var ret string
		return ret
	}
	return *o.Version
}

func (o *RedisSlotSpec) GetVersionOk() (*string, bool) {
	if o == nil || IsNil(o.Version) {
		return nil, false
	}
	return o.Version, true
}

func (o *RedisSlotSpec) HasVersion() bool {
	if o != nil && !IsNil(o.Version) {
		return true
	}

	return false
}

func (o *RedisSlotSpec) SetVersion(v string) {
	o.Version = &v
}

func (o RedisSlotSpec) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o RedisSlotSpec) ToMap() (map[string]interface{}, error) {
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

func (o *RedisSlotSpec) UnmarshalJSON(data []byte) (err error) {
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

	varRedisSlotSpec := _RedisSlotSpec{}

	decoder := json.NewDecoder(bytes.NewReader(data))
	decoder.DisallowUnknownFields()
	err = decoder.Decode(&varRedisSlotSpec)

	if err != nil {
		return err
	}

	*o = RedisSlotSpec(varRedisSlotSpec)

	return err
}

type NullableRedisSlotSpec struct {
	value *RedisSlotSpec
	isSet bool
}

func (v NullableRedisSlotSpec) Get() *RedisSlotSpec {
	return v.value
}

func (v *NullableRedisSlotSpec) Set(val *RedisSlotSpec) {
	v.value = val
	v.isSet = true
}

func (v NullableRedisSlotSpec) IsSet() bool {
	return v.isSet
}

func (v *NullableRedisSlotSpec) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableRedisSlotSpec(val *RedisSlotSpec) *NullableRedisSlotSpec {
	return &NullableRedisSlotSpec{value: val, isSet: true}
}

func (v NullableRedisSlotSpec) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableRedisSlotSpec) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
