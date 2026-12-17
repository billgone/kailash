package kailashclient

import (
	"encoding/json"
	"time"
)

var _ MappedNullable = &LoginResult{}

type LoginResult struct {
	ExpiresAt *time.Time `json:"expiresAt,omitempty"`
	Token     *string    `json:"token,omitempty"`
}

func NewLoginResult() *LoginResult {
	this := LoginResult{}
	return &this
}

func NewLoginResultWithDefaults() *LoginResult {
	this := LoginResult{}
	return &this
}

func (o *LoginResult) GetExpiresAt() time.Time {
	if o == nil || IsNil(o.ExpiresAt) {
		var ret time.Time
		return ret
	}
	return *o.ExpiresAt
}

func (o *LoginResult) GetExpiresAtOk() (*time.Time, bool) {
	if o == nil || IsNil(o.ExpiresAt) {
		return nil, false
	}
	return o.ExpiresAt, true
}

func (o *LoginResult) HasExpiresAt() bool {
	if o != nil && !IsNil(o.ExpiresAt) {
		return true
	}

	return false
}

func (o *LoginResult) SetExpiresAt(v time.Time) {
	o.ExpiresAt = &v
}

func (o *LoginResult) GetToken() string {
	if o == nil || IsNil(o.Token) {
		var ret string
		return ret
	}
	return *o.Token
}

func (o *LoginResult) GetTokenOk() (*string, bool) {
	if o == nil || IsNil(o.Token) {
		return nil, false
	}
	return o.Token, true
}

func (o *LoginResult) HasToken() bool {
	if o != nil && !IsNil(o.Token) {
		return true
	}

	return false
}

func (o *LoginResult) SetToken(v string) {
	o.Token = &v
}

func (o LoginResult) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o LoginResult) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.ExpiresAt) {
		toSerialize["expiresAt"] = o.ExpiresAt
	}
	if !IsNil(o.Token) {
		toSerialize["token"] = o.Token
	}
	return toSerialize, nil
}

type NullableLoginResult struct {
	value *LoginResult
	isSet bool
}

func (v NullableLoginResult) Get() *LoginResult {
	return v.value
}

func (v *NullableLoginResult) Set(val *LoginResult) {
	v.value = val
	v.isSet = true
}

func (v NullableLoginResult) IsSet() bool {
	return v.isSet
}

func (v *NullableLoginResult) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableLoginResult(val *LoginResult) *NullableLoginResult {
	return &NullableLoginResult{value: val, isSet: true}
}

func (v NullableLoginResult) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableLoginResult) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
