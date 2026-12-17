package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &SlotCredentials{}

type SlotCredentials struct {
	Password *string `json:"password,omitempty"`
	Token    *string `json:"token,omitempty"`
	Username *string `json:"username,omitempty"`
}

func NewSlotCredentials() *SlotCredentials {
	this := SlotCredentials{}
	return &this
}

func NewSlotCredentialsWithDefaults() *SlotCredentials {
	this := SlotCredentials{}
	return &this
}

func (o *SlotCredentials) GetPassword() string {
	if o == nil || IsNil(o.Password) {
		var ret string
		return ret
	}
	return *o.Password
}

func (o *SlotCredentials) GetPasswordOk() (*string, bool) {
	if o == nil || IsNil(o.Password) {
		return nil, false
	}
	return o.Password, true
}

func (o *SlotCredentials) HasPassword() bool {
	if o != nil && !IsNil(o.Password) {
		return true
	}

	return false
}

func (o *SlotCredentials) SetPassword(v string) {
	o.Password = &v
}

func (o *SlotCredentials) GetToken() string {
	if o == nil || IsNil(o.Token) {
		var ret string
		return ret
	}
	return *o.Token
}

func (o *SlotCredentials) GetTokenOk() (*string, bool) {
	if o == nil || IsNil(o.Token) {
		return nil, false
	}
	return o.Token, true
}

func (o *SlotCredentials) HasToken() bool {
	if o != nil && !IsNil(o.Token) {
		return true
	}

	return false
}

func (o *SlotCredentials) SetToken(v string) {
	o.Token = &v
}

func (o *SlotCredentials) GetUsername() string {
	if o == nil || IsNil(o.Username) {
		var ret string
		return ret
	}
	return *o.Username
}

func (o *SlotCredentials) GetUsernameOk() (*string, bool) {
	if o == nil || IsNil(o.Username) {
		return nil, false
	}
	return o.Username, true
}

func (o *SlotCredentials) HasUsername() bool {
	if o != nil && !IsNil(o.Username) {
		return true
	}

	return false
}

func (o *SlotCredentials) SetUsername(v string) {
	o.Username = &v
}

func (o SlotCredentials) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o SlotCredentials) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.Password) {
		toSerialize["password"] = o.Password
	}
	if !IsNil(o.Token) {
		toSerialize["token"] = o.Token
	}
	if !IsNil(o.Username) {
		toSerialize["username"] = o.Username
	}
	return toSerialize, nil
}

type NullableSlotCredentials struct {
	value *SlotCredentials
	isSet bool
}

func (v NullableSlotCredentials) Get() *SlotCredentials {
	return v.value
}

func (v *NullableSlotCredentials) Set(val *SlotCredentials) {
	v.value = val
	v.isSet = true
}

func (v NullableSlotCredentials) IsSet() bool {
	return v.isSet
}

func (v *NullableSlotCredentials) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableSlotCredentials(val *SlotCredentials) *NullableSlotCredentials {
	return &NullableSlotCredentials{value: val, isSet: true}
}

func (v NullableSlotCredentials) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableSlotCredentials) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
