package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &PgSeedSpec{}

type PgSeedSpec struct {
	Category *string `json:"category,omitempty"`

	SeedSql []string `json:"seedSql,omitempty"`
}

func NewPgSeedSpec() *PgSeedSpec {
	this := PgSeedSpec{}
	var category string = "postgresql"
	this.Category = &category
	return &this
}

func NewPgSeedSpecWithDefaults() *PgSeedSpec {
	this := PgSeedSpec{}
	var category string = "postgresql"
	this.Category = &category
	return &this
}

func (o *PgSeedSpec) GetCategory() string {
	if o == nil || IsNil(o.Category) {
		var ret string
		return ret
	}
	return *o.Category
}

func (o *PgSeedSpec) GetCategoryOk() (*string, bool) {
	if o == nil || IsNil(o.Category) {
		return nil, false
	}
	return o.Category, true
}

func (o *PgSeedSpec) HasCategory() bool {
	if o != nil && !IsNil(o.Category) {
		return true
	}

	return false
}

func (o *PgSeedSpec) SetCategory(v string) {
	o.Category = &v
}

func (o *PgSeedSpec) GetSeedSql() []string {
	if o == nil || IsNil(o.SeedSql) {
		var ret []string
		return ret
	}
	return o.SeedSql
}

func (o *PgSeedSpec) GetSeedSqlOk() ([]string, bool) {
	if o == nil || IsNil(o.SeedSql) {
		return nil, false
	}
	return o.SeedSql, true
}

func (o *PgSeedSpec) HasSeedSql() bool {
	if o != nil && !IsNil(o.SeedSql) {
		return true
	}

	return false
}

func (o *PgSeedSpec) SetSeedSql(v []string) {
	o.SeedSql = v
}

func (o PgSeedSpec) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o PgSeedSpec) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.Category) {
		toSerialize["category"] = o.Category
	}
	if !IsNil(o.SeedSql) {
		toSerialize["seedSql"] = o.SeedSql
	}
	return toSerialize, nil
}

type NullablePgSeedSpec struct {
	value *PgSeedSpec
	isSet bool
}

func (v NullablePgSeedSpec) Get() *PgSeedSpec {
	return v.value
}

func (v *NullablePgSeedSpec) Set(val *PgSeedSpec) {
	v.value = val
	v.isSet = true
}

func (v NullablePgSeedSpec) IsSet() bool {
	return v.isSet
}

func (v *NullablePgSeedSpec) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullablePgSeedSpec(val *PgSeedSpec) *NullablePgSeedSpec {
	return &NullablePgSeedSpec{value: val, isSet: true}
}

func (v NullablePgSeedSpec) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullablePgSeedSpec) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
