package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &PgConnection{}

type PgConnection struct {
	Category *string `json:"category,omitempty"`

	Database *string `json:"database,omitempty"`

	Host *string `json:"host,omitempty"`

	Parameters map[string]string `json:"parameters,omitempty"`

	Port *int32 `json:"port,omitempty"`

	Scheme *string `json:"scheme,omitempty"`

	SearchPath *string `json:"searchPath,omitempty"`
}

func NewPgConnection() *PgConnection {
	this := PgConnection{}
	var category string = "postgresql"
	this.Category = &category
	return &this
}

func NewPgConnectionWithDefaults() *PgConnection {
	this := PgConnection{}
	var category string = "postgresql"
	this.Category = &category
	return &this
}

func (o *PgConnection) GetCategory() string {
	if o == nil || IsNil(o.Category) {
		var ret string
		return ret
	}
	return *o.Category
}

func (o *PgConnection) GetCategoryOk() (*string, bool) {
	if o == nil || IsNil(o.Category) {
		return nil, false
	}
	return o.Category, true
}

func (o *PgConnection) HasCategory() bool {
	if o != nil && !IsNil(o.Category) {
		return true
	}

	return false
}

func (o *PgConnection) SetCategory(v string) {
	o.Category = &v
}

func (o *PgConnection) GetDatabase() string {
	if o == nil || IsNil(o.Database) {
		var ret string
		return ret
	}
	return *o.Database
}

func (o *PgConnection) GetDatabaseOk() (*string, bool) {
	if o == nil || IsNil(o.Database) {
		return nil, false
	}
	return o.Database, true
}

func (o *PgConnection) HasDatabase() bool {
	if o != nil && !IsNil(o.Database) {
		return true
	}

	return false
}

func (o *PgConnection) SetDatabase(v string) {
	o.Database = &v
}

func (o *PgConnection) GetHost() string {
	if o == nil || IsNil(o.Host) {
		var ret string
		return ret
	}
	return *o.Host
}

func (o *PgConnection) GetHostOk() (*string, bool) {
	if o == nil || IsNil(o.Host) {
		return nil, false
	}
	return o.Host, true
}

func (o *PgConnection) HasHost() bool {
	if o != nil && !IsNil(o.Host) {
		return true
	}

	return false
}

func (o *PgConnection) SetHost(v string) {
	o.Host = &v
}

func (o *PgConnection) GetParameters() map[string]string {
	if o == nil || IsNil(o.Parameters) {
		var ret map[string]string
		return ret
	}
	return o.Parameters
}

func (o *PgConnection) GetParametersOk() (map[string]string, bool) {
	if o == nil || IsNil(o.Parameters) {
		return map[string]string{}, false
	}
	return o.Parameters, true
}

func (o *PgConnection) HasParameters() bool {
	if o != nil && !IsNil(o.Parameters) {
		return true
	}

	return false
}

func (o *PgConnection) SetParameters(v map[string]string) {
	o.Parameters = v
}

func (o *PgConnection) GetPort() int32 {
	if o == nil || IsNil(o.Port) {
		var ret int32
		return ret
	}
	return *o.Port
}

func (o *PgConnection) GetPortOk() (*int32, bool) {
	if o == nil || IsNil(o.Port) {
		return nil, false
	}
	return o.Port, true
}

func (o *PgConnection) HasPort() bool {
	if o != nil && !IsNil(o.Port) {
		return true
	}

	return false
}

func (o *PgConnection) SetPort(v int32) {
	o.Port = &v
}

func (o *PgConnection) GetScheme() string {
	if o == nil || IsNil(o.Scheme) {
		var ret string
		return ret
	}
	return *o.Scheme
}

func (o *PgConnection) GetSchemeOk() (*string, bool) {
	if o == nil || IsNil(o.Scheme) {
		return nil, false
	}
	return o.Scheme, true
}

func (o *PgConnection) HasScheme() bool {
	if o != nil && !IsNil(o.Scheme) {
		return true
	}

	return false
}

func (o *PgConnection) SetScheme(v string) {
	o.Scheme = &v
}

func (o *PgConnection) GetSearchPath() string {
	if o == nil || IsNil(o.SearchPath) {
		var ret string
		return ret
	}
	return *o.SearchPath
}

func (o *PgConnection) GetSearchPathOk() (*string, bool) {
	if o == nil || IsNil(o.SearchPath) {
		return nil, false
	}
	return o.SearchPath, true
}

func (o *PgConnection) HasSearchPath() bool {
	if o != nil && !IsNil(o.SearchPath) {
		return true
	}

	return false
}

func (o *PgConnection) SetSearchPath(v string) {
	o.SearchPath = &v
}

func (o PgConnection) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o PgConnection) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.Category) {
		toSerialize["category"] = o.Category
	}
	if !IsNil(o.Database) {
		toSerialize["database"] = o.Database
	}
	if !IsNil(o.Host) {
		toSerialize["host"] = o.Host
	}
	if !IsNil(o.Parameters) {
		toSerialize["parameters"] = o.Parameters
	}
	if !IsNil(o.Port) {
		toSerialize["port"] = o.Port
	}
	if !IsNil(o.Scheme) {
		toSerialize["scheme"] = o.Scheme
	}
	if !IsNil(o.SearchPath) {
		toSerialize["searchPath"] = o.SearchPath
	}
	return toSerialize, nil
}

type NullablePgConnection struct {
	value *PgConnection
	isSet bool
}

func (v NullablePgConnection) Get() *PgConnection {
	return v.value
}

func (v *NullablePgConnection) Set(val *PgConnection) {
	v.value = val
	v.isSet = true
}

func (v NullablePgConnection) IsSet() bool {
	return v.isSet
}

func (v *NullablePgConnection) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullablePgConnection(val *PgConnection) *NullablePgConnection {
	return &NullablePgConnection{value: val, isSet: true}
}

func (v NullablePgConnection) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullablePgConnection) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
