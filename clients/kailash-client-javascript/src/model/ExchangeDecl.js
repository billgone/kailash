import ApiClient from '../ApiClient';

class ExchangeDecl {

    constructor(name, type) {

        ExchangeDecl.initialize(this, name, type);
    }

    static initialize(obj, name, type) {
        obj['name'] = name;
        obj['type'] = type;
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new ExchangeDecl();

            if (data.hasOwnProperty('arguments')) {
                obj['arguments'] = ApiClient.convertToType(data['arguments'], {'String': Object});
            }
            if (data.hasOwnProperty('durable')) {
                obj['durable'] = ApiClient.convertToType(data['durable'], 'Boolean');
            }
            if (data.hasOwnProperty('name')) {
                obj['name'] = ApiClient.convertToType(data['name'], 'String');
            }
            if (data.hasOwnProperty('type')) {
                obj['type'] = ApiClient.convertToType(data['type'], 'String');
            }
        }
        return obj;
    }

    static validateJSON(data) {

        for (const property of ExchangeDecl.RequiredProperties) {
            if (!data.hasOwnProperty(property)) {
                throw new Error("The required field `" + property + "` is not found in the JSON data: " + JSON.stringify(data));
            }
        }

        if (data['name'] && !(typeof data['name'] === 'string' || data['name'] instanceof String)) {
            throw new Error("Expected the field `name` to be a primitive type in the JSON string but got " + data['name']);
        }

        if (data['type'] && !(typeof data['type'] === 'string' || data['type'] instanceof String)) {
            throw new Error("Expected the field `type` to be a primitive type in the JSON string but got " + data['type']);
        }

        return true;
    }

}

ExchangeDecl.RequiredProperties = ["name", "type"];

ExchangeDecl.prototype['arguments'] = undefined;

ExchangeDecl.prototype['durable'] = undefined;

ExchangeDecl.prototype['name'] = undefined;

ExchangeDecl.prototype['type'] = undefined;

export default ExchangeDecl;
