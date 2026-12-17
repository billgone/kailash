package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &RabbitmqSeedSpec{}

type RabbitmqSeedSpec struct {
	Bindings []BindingDecl `json:"bindings,omitempty"`
	Category *string       `json:"category,omitempty"`

	Exchanges []ExchangeDecl `json:"exchanges,omitempty"`

	Queues []QueueDecl `json:"queues,omitempty"`
}

func NewRabbitmqSeedSpec() *RabbitmqSeedSpec {
	this := RabbitmqSeedSpec{}
	var category string = "rabbitmq"
	this.Category = &category
	return &this
}

func NewRabbitmqSeedSpecWithDefaults() *RabbitmqSeedSpec {
	this := RabbitmqSeedSpec{}
	var category string = "rabbitmq"
	this.Category = &category
	return &this
}

func (o *RabbitmqSeedSpec) GetBindings() []BindingDecl {
	if o == nil || IsNil(o.Bindings) {
		var ret []BindingDecl
		return ret
	}
	return o.Bindings
}

func (o *RabbitmqSeedSpec) GetBindingsOk() ([]BindingDecl, bool) {
	if o == nil || IsNil(o.Bindings) {
		return nil, false
	}
	return o.Bindings, true
}

func (o *RabbitmqSeedSpec) HasBindings() bool {
	if o != nil && !IsNil(o.Bindings) {
		return true
	}

	return false
}

func (o *RabbitmqSeedSpec) SetBindings(v []BindingDecl) {
	o.Bindings = v
}

func (o *RabbitmqSeedSpec) GetCategory() string {
	if o == nil || IsNil(o.Category) {
		var ret string
		return ret
	}
	return *o.Category
}

func (o *RabbitmqSeedSpec) GetCategoryOk() (*string, bool) {
	if o == nil || IsNil(o.Category) {
		return nil, false
	}
	return o.Category, true
}

func (o *RabbitmqSeedSpec) HasCategory() bool {
	if o != nil && !IsNil(o.Category) {
		return true
	}

	return false
}

func (o *RabbitmqSeedSpec) SetCategory(v string) {
	o.Category = &v
}

func (o *RabbitmqSeedSpec) GetExchanges() []ExchangeDecl {
	if o == nil || IsNil(o.Exchanges) {
		var ret []ExchangeDecl
		return ret
	}
	return o.Exchanges
}

func (o *RabbitmqSeedSpec) GetExchangesOk() ([]ExchangeDecl, bool) {
	if o == nil || IsNil(o.Exchanges) {
		return nil, false
	}
	return o.Exchanges, true
}

func (o *RabbitmqSeedSpec) HasExchanges() bool {
	if o != nil && !IsNil(o.Exchanges) {
		return true
	}

	return false
}

func (o *RabbitmqSeedSpec) SetExchanges(v []ExchangeDecl) {
	o.Exchanges = v
}

func (o *RabbitmqSeedSpec) GetQueues() []QueueDecl {
	if o == nil || IsNil(o.Queues) {
		var ret []QueueDecl
		return ret
	}
	return o.Queues
}

func (o *RabbitmqSeedSpec) GetQueuesOk() ([]QueueDecl, bool) {
	if o == nil || IsNil(o.Queues) {
		return nil, false
	}
	return o.Queues, true
}

func (o *RabbitmqSeedSpec) HasQueues() bool {
	if o != nil && !IsNil(o.Queues) {
		return true
	}

	return false
}

func (o *RabbitmqSeedSpec) SetQueues(v []QueueDecl) {
	o.Queues = v
}

func (o RabbitmqSeedSpec) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o RabbitmqSeedSpec) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.Bindings) {
		toSerialize["bindings"] = o.Bindings
	}
	if !IsNil(o.Category) {
		toSerialize["category"] = o.Category
	}
	if !IsNil(o.Exchanges) {
		toSerialize["exchanges"] = o.Exchanges
	}
	if !IsNil(o.Queues) {
		toSerialize["queues"] = o.Queues
	}
	return toSerialize, nil
}

type NullableRabbitmqSeedSpec struct {
	value *RabbitmqSeedSpec
	isSet bool
}

func (v NullableRabbitmqSeedSpec) Get() *RabbitmqSeedSpec {
	return v.value
}

func (v *NullableRabbitmqSeedSpec) Set(val *RabbitmqSeedSpec) {
	v.value = val
	v.isSet = true
}

func (v NullableRabbitmqSeedSpec) IsSet() bool {
	return v.isSet
}

func (v *NullableRabbitmqSeedSpec) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableRabbitmqSeedSpec(val *RabbitmqSeedSpec) *NullableRabbitmqSeedSpec {
	return &NullableRabbitmqSeedSpec{value: val, isSet: true}
}

func (v NullableRabbitmqSeedSpec) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableRabbitmqSeedSpec) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
