package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &UpdateOwnProfileRequest{}

type UpdateOwnProfileRequest struct {
	NickName *string `json:"nickName,omitempty"`
	Username *string `json:"username,omitempty" validate:"regexp=[A-Za-z0-9_.@-]+"`
}

func NewUpdateOwnProfileRequest() *UpdateOwnProfileRequest {
	this := UpdateOwnProfileRequest{}
	return &this
}

func NewUpdateOwnProfileRequestWithDefaults() *UpdateOwnProfileRequest {
	this := UpdateOwnProfileRequest{}
	return &this
}

func (o *UpdateOwnProfileRequest) GetNickName() string {
	if o == nil || IsNil(o.NickName) {
		var ret string
		return ret
	}
	return *o.NickName
}

func (o *UpdateOwnProfileRequest) GetNickNameOk() (*string, bool) {
	if o == nil || IsNil(o.NickName) {
		return nil, false
	}
	return o.NickName, true
}

func (o *UpdateOwnProfileRequest) HasNickName() bool {
	if o != nil && !IsNil(o.NickName) {
		return true
	}

	return false
}

func (o *UpdateOwnProfileRequest) SetNickName(v string) {
	o.NickName = &v
}

func (o *UpdateOwnProfileRequest) GetUsername() string {
	if o == nil || IsNil(o.Username) {
		var ret string
		return ret
	}
	return *o.Username
}

func (o *UpdateOwnProfileRequest) GetUsernameOk() (*string, bool) {
	if o == nil || IsNil(o.Username) {
		return nil, false
	}
	return o.Username, true
}

func (o *UpdateOwnProfileRequest) HasUsername() bool {
	if o != nil && !IsNil(o.Username) {
		return true
	}

	return false
}

func (o *UpdateOwnProfileRequest) SetUsername(v string) {
	o.Username = &v
}

func (o UpdateOwnProfileRequest) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o UpdateOwnProfileRequest) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.NickName) {
		toSerialize["nickName"] = o.NickName
	}
	if !IsNil(o.Username) {
		toSerialize["username"] = o.Username
	}
	return toSerialize, nil
}

type NullableUpdateOwnProfileRequest struct {
	value *UpdateOwnProfileRequest
	isSet bool
}

func (v NullableUpdateOwnProfileRequest) Get() *UpdateOwnProfileRequest {
	return v.value
}

func (v *NullableUpdateOwnProfileRequest) Set(val *UpdateOwnProfileRequest) {
	v.value = val
	v.isSet = true
}

func (v NullableUpdateOwnProfileRequest) IsSet() bool {
	return v.isSet
}

func (v *NullableUpdateOwnProfileRequest) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableUpdateOwnProfileRequest(val *UpdateOwnProfileRequest) *NullableUpdateOwnProfileRequest {
	return &NullableUpdateOwnProfileRequest{value: val, isSet: true}
}

func (v NullableUpdateOwnProfileRequest) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableUpdateOwnProfileRequest) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
