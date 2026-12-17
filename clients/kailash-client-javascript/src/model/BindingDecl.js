import ApiClient from '../ApiClient';

class BindingDecl {

    constructor(destination, source) {

        BindingDecl.initialize(this, destination, source);
    }

    static initialize(obj, destination, source) {
        obj['destination'] = destination;
        obj['source'] = source;
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new BindingDecl();

            if (data.hasOwnProperty('arguments')) {
                obj['arguments'] = ApiClient.convertToType(data['arguments'], {'String': Object});
            }
            if (data.hasOwnProperty('destination')) {
                obj['destination'] = ApiClient.convertToType(data['destination'], 'String');
            }
            if (data.hasOwnProperty('routingKey')) {
                obj['routingKey'] = ApiClient.convertToType(data['routingKey'], 'String');
            }
            if (data.hasOwnProperty('source')) {
                obj['source'] = ApiClient.convertToType(data['source'], 'String');
            }
        }
        return obj;
    }

    static validateJSON(data) {

        for (const property of BindingDecl.RequiredProperties) {
            if (!data.hasOwnProperty(property)) {
                throw new Error("The required field `" + property + "` is not found in the JSON data: " + JSON.stringify(data));
            }
        }

        if (data['destination'] && !(typeof data['destination'] === 'string' || data['destination'] instanceof String)) {
            throw new Error("Expected the field `destination` to be a primitive type in the JSON string but got " + data['destination']);
        }

        if (data['routingKey'] && !(typeof data['routingKey'] === 'string' || data['routingKey'] instanceof String)) {
            throw new Error("Expected the field `routingKey` to be a primitive type in the JSON string but got " + data['routingKey']);
        }

        if (data['source'] && !(typeof data['source'] === 'string' || data['source'] instanceof String)) {
            throw new Error("Expected the field `source` to be a primitive type in the JSON string but got " + data['source']);
        }

        return true;
    }

}

BindingDecl.RequiredProperties = ["destination", "source"];

BindingDecl.prototype['arguments'] = undefined;

BindingDecl.prototype['destination'] = undefined;

BindingDecl.prototype['routingKey'] = undefined;

BindingDecl.prototype['source'] = undefined;

export default BindingDecl;
