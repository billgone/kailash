package kailashclient

import (
	"bytes"
	"encoding/json"
	"fmt"
)

var _ MappedNullable = &PgSlotSpec{}

type PgSlotSpec struct {
	CallerApp string `json:"callerApp"`

	CallerRun string  `json:"callerRun"`
	Category  *string `json:"category,omitempty"`

	CreateSchemaPrivilege *bool     `json:"createSchemaPrivilege,omitempty"`
	Pool                  *PoolSpec `json:"pool,omitempty"`

	PrecreateResource    *bool            `json:"precreateResource,omitempty"`
	RequestedCredentials *SlotCredentials `json:"requestedCredentials,omitempty"`

	SchemaSuffix string      `json:"schemaSuffix"`
	Seed         *PgSeedSpec `json:"seed,omitempty"`

	TimeoutSeconds int32 `json:"timeoutSeconds"`

	Version *string `json:"version,omitempty"`
}

type _PgSlotSpec PgSlotSpec

func NewPgSlotSpec(callerApp string, callerRun string, schemaSuffix string, timeoutSeconds int32) *PgSlotSpec {
	this := PgSlotSpec{}
	this.CallerApp = callerApp
	this.CallerRun = callerRun
	var category string = "postgresql"
	this.Category = &category
	this.SchemaSuffix = schemaSuffix
	this.TimeoutSeconds = timeoutSeconds
	return &this
}

func NewPgSlotSpecWithDefaults() *PgSlotSpec {
	this := PgSlotSpec{}
	var category string = "postgresql"
	this.Category = &category
	return &this
}

func (o *PgSlotSpec) GetCallerApp() string {
	if o == nil {
		var ret string
		return ret
	}

	return o.CallerApp
}

func (o *PgSlotSpec) GetCallerAppOk() (*string, bool) {
	if o == nil {
		return nil, false
	}
	return &o.CallerApp, true
}

func (o *PgSlotSpec) SetCallerApp(v string) {
	o.CallerApp = v
}

func (o *PgSlotSpec) GetCallerRun() string {
	if o == nil {
		var ret string
		return ret
	}

	return o.CallerRun
}

func (o *PgSlotSpec) GetCallerRunOk() (*string, bool) {
	if o == nil {
		return nil, false
	}
	return &o.CallerRun, true
}

func (o *PgSlotSpec) SetCallerRun(v string) {
	o.CallerRun = v
}

func (o *PgSlotSpec) GetCategory() string {
	if o == nil || IsNil(o.Category) {
		var ret string
		return ret
	}
	return *o.Category
}

func (o *PgSlotSpec) GetCategoryOk() (*string, bool) {
	if o == nil || IsNil(o.Category) {
		return nil, false
	}
	return o.Category, true
}

func (o *PgSlotSpec) HasCategory() bool {
	if o != nil && !IsNil(o.Category) {
		return true
	}

	return false
}

func (o *PgSlotSpec) SetCategory(v string) {
	o.Category = &v
}

func (o *PgSlotSpec) GetCreateSchemaPrivilege() bool {
	if o == nil || IsNil(o.CreateSchemaPrivilege) {
		var ret bool
		return ret
	}
	return *o.CreateSchemaPrivilege
}

func (o *PgSlotSpec) GetCreateSchemaPrivilegeOk() (*bool, bool) {
	if o == nil || IsNil(o.CreateSchemaPrivilege) {
		return nil, false
	}
	return o.CreateSchemaPrivilege, true
}

func (o *PgSlotSpec) HasCreateSchemaPrivilege() bool {
	if o != nil && !IsNil(o.CreateSchemaPrivilege) {
		return true
	}

	return false
}

func (o *PgSlotSpec) SetCreateSchemaPrivilege(v bool) {
	o.CreateSchemaPrivilege = &v
}

func (o *PgSlotSpec) GetPool() PoolSpec {
	if o == nil || IsNil(o.Pool) {
		var ret PoolSpec
		return ret
	}
	return *o.Pool
}

func (o *PgSlotSpec) GetPoolOk() (*PoolSpec, bool) {
	if o == nil || IsNil(o.Pool) {
		return nil, false
	}
	return o.Pool, true
}

func (o *PgSlotSpec) HasPool() bool {
	if o != nil && !IsNil(o.Pool) {
		return true
	}

	return false
}

func (o *PgSlotSpec) SetPool(v PoolSpec) {
	o.Pool = &v
}

func (o *PgSlotSpec) GetPrecreateResource() bool {
	if o == nil || IsNil(o.PrecreateResource) {
		var ret bool
		return ret
	}
	return *o.PrecreateResource
}

func (o *PgSlotSpec) GetPrecreateResourceOk() (*bool, bool) {
	if o == nil || IsNil(o.PrecreateResource) {
		return nil, false
	}
	return o.PrecreateResource, true
}

func (o *PgSlotSpec) HasPrecreateResource() bool {
	if o != nil && !IsNil(o.PrecreateResource) {
		return true
	}

	return false
}

func (o *PgSlotSpec) SetPrecreateResource(v bool) {
	o.PrecreateResource = &v
}

func (o *PgSlotSpec) GetRequestedCredentials() SlotCredentials {
	if o == nil || IsNil(o.RequestedCredentials) {
		var ret SlotCredentials
		return ret
	}
	return *o.RequestedCredentials
}

func (o *PgSlotSpec) GetRequestedCredentialsOk() (*SlotCredentials, bool) {
	if o == nil || IsNil(o.RequestedCredentials) {
		return nil, false
	}
	return o.RequestedCredentials, true
}

func (o *PgSlotSpec) HasRequestedCredentials() bool {
	if o != nil && !IsNil(o.RequestedCredentials) {
		return true
	}

	return false
}

func (o *PgSlotSpec) SetRequestedCredentials(v SlotCredentials) {
	o.RequestedCredentials = &v
}

func (o *PgSlotSpec) GetSchemaSuffix() string {
	if o == nil {
		var ret string
		return ret
	}

	return o.SchemaSuffix
}

func (o *PgSlotSpec) GetSchemaSuffixOk() (*string, bool) {
	if o == nil {
		return nil, false
	}
	return &o.SchemaSuffix, true
}

func (o *PgSlotSpec) SetSchemaSuffix(v string) {
	o.SchemaSuffix = v
}

func (o *PgSlotSpec) GetSeed() PgSeedSpec {
	if o == nil || IsNil(o.Seed) {
		var ret PgSeedSpec
		return ret
	}
	return *o.Seed
}

func (o *PgSlotSpec) GetSeedOk() (*PgSeedSpec, bool) {
	if o == nil || IsNil(o.Seed) {
		return nil, false
	}
	return o.Seed, true
}

func (o *PgSlotSpec) HasSeed() bool {
	if o != nil && !IsNil(o.Seed) {
		return true
	}

	return false
}

func (o *PgSlotSpec) SetSeed(v PgSeedSpec) {
	o.Seed = &v
}

func (o *PgSlotSpec) GetTimeoutSeconds() int32 {
	if o == nil {
		var ret int32
		return ret
	}

	return o.TimeoutSeconds
}

func (o *PgSlotSpec) GetTimeoutSecondsOk() (*int32, bool) {
	if o == nil {
		return nil, false
	}
	return &o.TimeoutSeconds, true
}

func (o *PgSlotSpec) SetTimeoutSeconds(v int32) {
	o.TimeoutSeconds = v
}

func (o *PgSlotSpec) GetVersion() string {
	if o == nil || IsNil(o.Version) {
		var ret string
		return ret
	}
	return *o.Version
}

func (o *PgSlotSpec) GetVersionOk() (*string, bool) {
	if o == nil || IsNil(o.Version) {
		return nil, false
	}
	return o.Version, true
}

func (o *PgSlotSpec) HasVersion() bool {
	if o != nil && !IsNil(o.Version) {
		return true
	}

	return false
}

func (o *PgSlotSpec) SetVersion(v string) {
	o.Version = &v
}

func (o PgSlotSpec) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o PgSlotSpec) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	toSerialize["callerApp"] = o.CallerApp
	toSerialize["callerRun"] = o.CallerRun
	if !IsNil(o.Category) {
		toSerialize["category"] = o.Category
	}
	if !IsNil(o.CreateSchemaPrivilege) {
		toSerialize["createSchemaPrivilege"] = o.CreateSchemaPrivilege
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
	toSerialize["schemaSuffix"] = o.SchemaSuffix
	if !IsNil(o.Seed) {
		toSerialize["seed"] = o.Seed
	}
	toSerialize["timeoutSeconds"] = o.TimeoutSeconds
	if !IsNil(o.Version) {
		toSerialize["version"] = o.Version
	}
	return toSerialize, nil
}

func (o *PgSlotSpec) UnmarshalJSON(data []byte) (err error) {
	requiredProperties := []string{
		"callerApp",
		"callerRun",
		"schemaSuffix",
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

	varPgSlotSpec := _PgSlotSpec{}

	decoder := json.NewDecoder(bytes.NewReader(data))
	decoder.DisallowUnknownFields()
	err = decoder.Decode(&varPgSlotSpec)

	if err != nil {
		return err
	}

	*o = PgSlotSpec(varPgSlotSpec)

	return err
}

type NullablePgSlotSpec struct {
	value *PgSlotSpec
	isSet bool
}

func (v NullablePgSlotSpec) Get() *PgSlotSpec {
	return v.value
}

func (v *NullablePgSlotSpec) Set(val *PgSlotSpec) {
	v.value = val
	v.isSet = true
}

func (v NullablePgSlotSpec) IsSet() bool {
	return v.isSet
}

func (v *NullablePgSlotSpec) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullablePgSlotSpec(val *PgSlotSpec) *NullablePgSlotSpec {
	return &NullablePgSlotSpec{value: val, isSet: true}
}

func (v NullablePgSlotSpec) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullablePgSlotSpec) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
