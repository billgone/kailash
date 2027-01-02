package kailashclient

import (
	"bytes"
	"encoding/json"
	"fmt"
)

var _ MappedNullable = &MysqlSlotSpec{}

type MysqlSlotSpec struct {
	CallerApp string `json:"callerApp"`

	CallerRun string  `json:"callerRun"`
	Category  *string `json:"category,omitempty"`

	CreateSchemaPrivilege *bool `json:"createSchemaPrivilege,omitempty"`

	DatabaseName *string   `json:"databaseName,omitempty"`
	Pool         *PoolSpec `json:"pool,omitempty"`

	PrecreateResource    *bool            `json:"precreateResource,omitempty"`
	RequestedCredentials *SlotCredentials `json:"requestedCredentials,omitempty"`
	Seed                 *MysqlSeedSpec   `json:"seed,omitempty"`

	TimeoutSeconds int32 `json:"timeoutSeconds"`

	Version *string `json:"version,omitempty"`
}

type _MysqlSlotSpec MysqlSlotSpec

func NewMysqlSlotSpec(callerApp string, callerRun string, timeoutSeconds int32) *MysqlSlotSpec {
	this := MysqlSlotSpec{}
	this.CallerApp = callerApp
	this.CallerRun = callerRun
	var category string = "mysql"
	this.Category = &category
	this.TimeoutSeconds = timeoutSeconds
	return &this
}

func NewMysqlSlotSpecWithDefaults() *MysqlSlotSpec {
	this := MysqlSlotSpec{}
	var category string = "mysql"
	this.Category = &category
	return &this
}

func (o *MysqlSlotSpec) GetCallerApp() string {
	if o == nil {
		var ret string
		return ret
	}

	return o.CallerApp
}

func (o *MysqlSlotSpec) GetCallerAppOk() (*string, bool) {
	if o == nil {
		return nil, false
	}
	return &o.CallerApp, true
}

func (o *MysqlSlotSpec) SetCallerApp(v string) {
	o.CallerApp = v
}

func (o *MysqlSlotSpec) GetCallerRun() string {
	if o == nil {
		var ret string
		return ret
	}

	return o.CallerRun
}

func (o *MysqlSlotSpec) GetCallerRunOk() (*string, bool) {
	if o == nil {
		return nil, false
	}
	return &o.CallerRun, true
}

func (o *MysqlSlotSpec) SetCallerRun(v string) {
	o.CallerRun = v
}

func (o *MysqlSlotSpec) GetCategory() string {
	if o == nil || IsNil(o.Category) {
		var ret string
		return ret
	}
	return *o.Category
}

func (o *MysqlSlotSpec) GetCategoryOk() (*string, bool) {
	if o == nil || IsNil(o.Category) {
		return nil, false
	}
	return o.Category, true
}

func (o *MysqlSlotSpec) HasCategory() bool {
	if o != nil && !IsNil(o.Category) {
		return true
	}

	return false
}

func (o *MysqlSlotSpec) SetCategory(v string) {
	o.Category = &v
}

func (o *MysqlSlotSpec) GetCreateSchemaPrivilege() bool {
	if o == nil || IsNil(o.CreateSchemaPrivilege) {
		var ret bool
		return ret
	}
	return *o.CreateSchemaPrivilege
}

func (o *MysqlSlotSpec) GetCreateSchemaPrivilegeOk() (*bool, bool) {
	if o == nil || IsNil(o.CreateSchemaPrivilege) {
		return nil, false
	}
	return o.CreateSchemaPrivilege, true
}

func (o *MysqlSlotSpec) HasCreateSchemaPrivilege() bool {
	if o != nil && !IsNil(o.CreateSchemaPrivilege) {
		return true
	}

	return false
}

func (o *MysqlSlotSpec) SetCreateSchemaPrivilege(v bool) {
	o.CreateSchemaPrivilege = &v
}

func (o *MysqlSlotSpec) GetDatabaseName() string {
	if o == nil || IsNil(o.DatabaseName) {
		var ret string
		return ret
	}
	return *o.DatabaseName
}

func (o *MysqlSlotSpec) GetDatabaseNameOk() (*string, bool) {
	if o == nil || IsNil(o.DatabaseName) {
		return nil, false
	}
	return o.DatabaseName, true
}

func (o *MysqlSlotSpec) HasDatabaseName() bool {
	if o != nil && !IsNil(o.DatabaseName) {
		return true
	}

	return false
}

func (o *MysqlSlotSpec) SetDatabaseName(v string) {
	o.DatabaseName = &v
}

func (o *MysqlSlotSpec) GetPool() PoolSpec {
	if o == nil || IsNil(o.Pool) {
		var ret PoolSpec
		return ret
	}
	return *o.Pool
}

func (o *MysqlSlotSpec) GetPoolOk() (*PoolSpec, bool) {
	if o == nil || IsNil(o.Pool) {
		return nil, false
	}
	return o.Pool, true
}

func (o *MysqlSlotSpec) HasPool() bool {
	if o != nil && !IsNil(o.Pool) {
		return true
	}

	return false
}

func (o *MysqlSlotSpec) SetPool(v PoolSpec) {
	o.Pool = &v
}

func (o *MysqlSlotSpec) GetPrecreateResource() bool {
	if o == nil || IsNil(o.PrecreateResource) {
		var ret bool
		return ret
	}
	return *o.PrecreateResource
}

func (o *MysqlSlotSpec) GetPrecreateResourceOk() (*bool, bool) {
	if o == nil || IsNil(o.PrecreateResource) {
		return nil, false
	}
	return o.PrecreateResource, true
}

func (o *MysqlSlotSpec) HasPrecreateResource() bool {
	if o != nil && !IsNil(o.PrecreateResource) {
		return true
	}

	return false
}

func (o *MysqlSlotSpec) SetPrecreateResource(v bool) {
	o.PrecreateResource = &v
}

func (o *MysqlSlotSpec) GetRequestedCredentials() SlotCredentials {
	if o == nil || IsNil(o.RequestedCredentials) {
		var ret SlotCredentials
		return ret
	}
	return *o.RequestedCredentials
}

func (o *MysqlSlotSpec) GetRequestedCredentialsOk() (*SlotCredentials, bool) {
	if o == nil || IsNil(o.RequestedCredentials) {
		return nil, false
	}
	return o.RequestedCredentials, true
}

func (o *MysqlSlotSpec) HasRequestedCredentials() bool {
	if o != nil && !IsNil(o.RequestedCredentials) {
		return true
	}

	return false
}

func (o *MysqlSlotSpec) SetRequestedCredentials(v SlotCredentials) {
	o.RequestedCredentials = &v
}

func (o *MysqlSlotSpec) GetSeed() MysqlSeedSpec {
	if o == nil || IsNil(o.Seed) {
		var ret MysqlSeedSpec
		return ret
	}
	return *o.Seed
}

func (o *MysqlSlotSpec) GetSeedOk() (*MysqlSeedSpec, bool) {
	if o == nil || IsNil(o.Seed) {
		return nil, false
	}
	return o.Seed, true
}

func (o *MysqlSlotSpec) HasSeed() bool {
	if o != nil && !IsNil(o.Seed) {
		return true
	}

	return false
}

func (o *MysqlSlotSpec) SetSeed(v MysqlSeedSpec) {
	o.Seed = &v
}

func (o *MysqlSlotSpec) GetTimeoutSeconds() int32 {
	if o == nil {
		var ret int32
		return ret
	}

	return o.TimeoutSeconds
}

func (o *MysqlSlotSpec) GetTimeoutSecondsOk() (*int32, bool) {
	if o == nil {
		return nil, false
	}
	return &o.TimeoutSeconds, true
}

func (o *MysqlSlotSpec) SetTimeoutSeconds(v int32) {
	o.TimeoutSeconds = v
}

func (o *MysqlSlotSpec) GetVersion() string {
	if o == nil || IsNil(o.Version) {
		var ret string
		return ret
	}
	return *o.Version
}

func (o *MysqlSlotSpec) GetVersionOk() (*string, bool) {
	if o == nil || IsNil(o.Version) {
		return nil, false
	}
	return o.Version, true
}

func (o *MysqlSlotSpec) HasVersion() bool {
	if o != nil && !IsNil(o.Version) {
		return true
	}

	return false
}

func (o *MysqlSlotSpec) SetVersion(v string) {
	o.Version = &v
}

func (o MysqlSlotSpec) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o MysqlSlotSpec) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	toSerialize["callerApp"] = o.CallerApp
	toSerialize["callerRun"] = o.CallerRun
	if !IsNil(o.Category) {
		toSerialize["category"] = o.Category
	}
	if !IsNil(o.CreateSchemaPrivilege) {
		toSerialize["createSchemaPrivilege"] = o.CreateSchemaPrivilege
	}
	if !IsNil(o.DatabaseName) {
		toSerialize["databaseName"] = o.DatabaseName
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

func (o *MysqlSlotSpec) UnmarshalJSON(data []byte) (err error) {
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

	varMysqlSlotSpec := _MysqlSlotSpec{}

	decoder := json.NewDecoder(bytes.NewReader(data))
	decoder.DisallowUnknownFields()
	err = decoder.Decode(&varMysqlSlotSpec)

	if err != nil {
		return err
	}

	*o = MysqlSlotSpec(varMysqlSlotSpec)

	return err
}

type NullableMysqlSlotSpec struct {
	value *MysqlSlotSpec
	isSet bool
}

func (v NullableMysqlSlotSpec) Get() *MysqlSlotSpec {
	return v.value
}

func (v *NullableMysqlSlotSpec) Set(val *MysqlSlotSpec) {
	v.value = val
	v.isSet = true
}

func (v NullableMysqlSlotSpec) IsSet() bool {
	return v.isSet
}

func (v *NullableMysqlSlotSpec) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableMysqlSlotSpec(val *MysqlSlotSpec) *NullableMysqlSlotSpec {
	return &NullableMysqlSlotSpec{value: val, isSet: true}
}

func (v NullableMysqlSlotSpec) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableMysqlSlotSpec) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
