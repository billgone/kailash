package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &MysqlConnection{}

type MysqlConnection struct {
	Category *string `json:"category,omitempty"`

	Database *string `json:"database,omitempty"`

	Host *string `json:"host,omitempty"`

	Port *int32 `json:"port,omitempty"`

	Scheme *string `json:"scheme,omitempty"`
}

func NewMysqlConnection() *MysqlConnection {
	this := MysqlConnection{}
	var category string = "mysql"
	this.Category = &category
	return &this
}

func NewMysqlConnectionWithDefaults() *MysqlConnection {
	this := MysqlConnection{}
	var category string = "mysql"
	this.Category = &category
	return &this
}

func (o *MysqlConnection) GetCategory() string {
	if o == nil || IsNil(o.Category) {
		var ret string
		return ret
	}
	return *o.Category
}

func (o *MysqlConnection) GetCategoryOk() (*string, bool) {
	if o == nil || IsNil(o.Category) {
		return nil, false
	}
	return o.Category, true
}

func (o *MysqlConnection) HasCategory() bool {
	if o != nil && !IsNil(o.Category) {
		return true
	}

	return false
}

func (o *MysqlConnection) SetCategory(v string) {
	o.Category = &v
}

func (o *MysqlConnection) GetDatabase() string {
	if o == nil || IsNil(o.Database) {
		var ret string
		return ret
	}
	return *o.Database
}

func (o *MysqlConnection) GetDatabaseOk() (*string, bool) {
	if o == nil || IsNil(o.Database) {
		return nil, false
	}
	return o.Database, true
}

func (o *MysqlConnection) HasDatabase() bool {
	if o != nil && !IsNil(o.Database) {
		return true
	}

	return false
}

func (o *MysqlConnection) SetDatabase(v string) {
	o.Database = &v
}

func (o *MysqlConnection) GetHost() string {
	if o == nil || IsNil(o.Host) {
		var ret string
		return ret
	}
	return *o.Host
}

func (o *MysqlConnection) GetHostOk() (*string, bool) {
	if o == nil || IsNil(o.Host) {
		return nil, false
	}
	return o.Host, true
}

func (o *MysqlConnection) HasHost() bool {
	if o != nil && !IsNil(o.Host) {
		return true
	}

	return false
}

func (o *MysqlConnection) SetHost(v string) {
	o.Host = &v
}

func (o *MysqlConnection) GetPort() int32 {
	if o == nil || IsNil(o.Port) {
		var ret int32
		return ret
	}
	return *o.Port
}

func (o *MysqlConnection) GetPortOk() (*int32, bool) {
	if o == nil || IsNil(o.Port) {
		return nil, false
	}
	return o.Port, true
}

func (o *MysqlConnection) HasPort() bool {
	if o != nil && !IsNil(o.Port) {
		return true
	}

	return false
}

func (o *MysqlConnection) SetPort(v int32) {
	o.Port = &v
}

func (o *MysqlConnection) GetScheme() string {
	if o == nil || IsNil(o.Scheme) {
		var ret string
		return ret
	}
	return *o.Scheme
}

func (o *MysqlConnection) GetSchemeOk() (*string, bool) {
	if o == nil || IsNil(o.Scheme) {
		return nil, false
	}
	return o.Scheme, true
}

func (o *MysqlConnection) HasScheme() bool {
	if o != nil && !IsNil(o.Scheme) {
		return true
	}

	return false
}

func (o *MysqlConnection) SetScheme(v string) {
	o.Scheme = &v
}

func (o MysqlConnection) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o MysqlConnection) ToMap() (map[string]interface{}, error) {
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
	if !IsNil(o.Port) {
		toSerialize["port"] = o.Port
	}
	if !IsNil(o.Scheme) {
		toSerialize["scheme"] = o.Scheme
	}
	return toSerialize, nil
}

type NullableMysqlConnection struct {
	value *MysqlConnection
	isSet bool
}

func (v NullableMysqlConnection) Get() *MysqlConnection {
	return v.value
}

func (v *NullableMysqlConnection) Set(val *MysqlConnection) {
	v.value = val
	v.isSet = true
}

func (v NullableMysqlConnection) IsSet() bool {
	return v.isSet
}

func (v *NullableMysqlConnection) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableMysqlConnection(val *MysqlConnection) *NullableMysqlConnection {
	return &NullableMysqlConnection{value: val, isSet: true}
}

func (v NullableMysqlConnection) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableMysqlConnection) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
