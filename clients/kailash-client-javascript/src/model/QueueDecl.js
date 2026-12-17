import ApiClient from '../ApiClient';

class QueueDecl {

    constructor(name) {

        QueueDecl.initialize(this, name);
    }

    static initialize(obj, name) {
        obj['name'] = name;
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new QueueDecl();

            if (data.hasOwnProperty('arguments')) {
                obj['arguments'] = ApiClient.convertToType(data['arguments'], {'String': Object});
            }
            if (data.hasOwnProperty('autoDelete')) {
                obj['autoDelete'] = ApiClient.convertToType(data['autoDelete'], 'Boolean');
            }
            if (data.hasOwnProperty('durable')) {
                obj['durable'] = ApiClient.convertToType(data['durable'], 'Boolean');
            }
            if (data.hasOwnProperty('exclusive')) {
                obj['exclusive'] = ApiClient.convertToType(data['exclusive'], 'Boolean');
            }
            if (data.hasOwnProperty('name')) {
                obj['name'] = ApiClient.convertToType(data['name'], 'String');
            }
        }
        return obj;
    }

    static validateJSON(data) {

        for (const property of QueueDecl.RequiredProperties) {
            if (!data.hasOwnProperty(property)) {
                throw new Error("The required field `" + property + "` is not found in the JSON data: " + JSON.stringify(data));
            }
        }

        if (data['name'] && !(typeof data['name'] === 'string' || data['name'] instanceof String)) {
            throw new Error("Expected the field `name` to be a primitive type in the JSON string but got " + data['name']);
        }

        return true;
    }

}

QueueDecl.RequiredProperties = ["name"];

QueueDecl.prototype['arguments'] = undefined;

QueueDecl.prototype['autoDelete'] = undefined;

QueueDecl.prototype['durable'] = undefined;

QueueDecl.prototype['exclusive'] = undefined;

QueueDecl.prototype['name'] = undefined;

export default QueueDecl;
