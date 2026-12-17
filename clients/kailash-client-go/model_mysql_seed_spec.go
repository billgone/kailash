package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &MysqlSeedSpec{}

type MysqlSeedSpec struct {
	Category *string `json:"category,omitempty"`

	SeedSql []string `json:"seedSql,omitempty"`
}

func NewMysqlSeedSpec() *MysqlSeedSpec {
	this := MysqlSeedSpec{}
	var category string = "mysql"
	this.Category = &category
	return &this
}

func NewMysqlSeedSpecWithDefaults() *MysqlSeedSpec {
	this := MysqlSeedSpec{}
	var category string = "mysql"
	this.Category = &category
	return &this
}

func (o *MysqlSeedSpec) GetCategory() string {
	if o == nil || IsNil(o.Category) {
		var ret string
		return ret
	}
	return *o.Category
}

func (o *MysqlSeedSpec) GetCategoryOk() (*string, bool) {
	if o == nil || IsNil(o.Category) {
		return nil, false
	}
	return o.Category, true
}

func (o *MysqlSeedSpec) HasCategory() bool {
	if o != nil && !IsNil(o.Category) {
		return true
	}

	return false
}

func (o *MysqlSeedSpec) SetCategory(v string) {
	o.Category = &v
}

func (o *MysqlSeedSpec) GetSeedSql() []string {
	if o == nil || IsNil(o.SeedSql) {
		var ret []string
		return ret
	}
	return o.SeedSql
}

func (o *MysqlSeedSpec) GetSeedSqlOk() ([]string, bool) {
	if o == nil || IsNil(o.SeedSql) {
		return nil, false
	}
	return o.SeedSql, true
}

func (o *MysqlSeedSpec) HasSeedSql() bool {
	if o != nil && !IsNil(o.SeedSql) {
		return true
	}

	return false
}

func (o *MysqlSeedSpec) SetSeedSql(v []string) {
	o.SeedSql = v
}

func (o MysqlSeedSpec) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o MysqlSeedSpec) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.Category) {
		toSerialize["category"] = o.Category
	}
	if !IsNil(o.SeedSql) {
		toSerialize["seedSql"] = o.SeedSql
	}
	return toSerialize, nil
}

type NullableMysqlSeedSpec struct {
	value *MysqlSeedSpec
	isSet bool
}

func (v NullableMysqlSeedSpec) Get() *MysqlSeedSpec {
	return v.value
}

func (v *NullableMysqlSeedSpec) Set(val *MysqlSeedSpec) {
	v.value = val
	v.isSet = true
}

func (v NullableMysqlSeedSpec) IsSet() bool {
	return v.isSet
}

func (v *NullableMysqlSeedSpec) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableMysqlSeedSpec(val *MysqlSeedSpec) *NullableMysqlSeedSpec {
	return &NullableMysqlSeedSpec{value: val, isSet: true}
}

func (v NullableMysqlSeedSpec) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableMysqlSeedSpec) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
