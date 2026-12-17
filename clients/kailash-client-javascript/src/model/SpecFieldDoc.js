import ApiClient from '../ApiClient';

class SpecFieldDoc {

    constructor() {

        SpecFieldDoc.initialize(this);
    }

    static initialize(obj) {
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new SpecFieldDoc();

            if (data.hasOwnProperty('description')) {
                obj['description'] = ApiClient.convertToType(data['description'], 'String');
            }
            if (data.hasOwnProperty('jsonType')) {
                obj['jsonType'] = ApiClient.convertToType(data['jsonType'], 'String');
            }
            if (data.hasOwnProperty('name')) {
                obj['name'] = ApiClient.convertToType(data['name'], 'String');
            }
            if (data.hasOwnProperty('required')) {
                obj['required'] = ApiClient.convertToType(data['required'], 'Boolean');
            }
        }
        return obj;
    }

    static validateJSON(data) {

        if (data['description'] && !(typeof data['description'] === 'string' || data['description'] instanceof String)) {
            throw new Error("Expected the field `description` to be a primitive type in the JSON string but got " + data['description']);
        }

        if (data['jsonType'] && !(typeof data['jsonType'] === 'string' || data['jsonType'] instanceof String)) {
            throw new Error("Expected the field `jsonType` to be a primitive type in the JSON string but got " + data['jsonType']);
        }

        if (data['name'] && !(typeof data['name'] === 'string' || data['name'] instanceof String)) {
            throw new Error("Expected the field `name` to be a primitive type in the JSON string but got " + data['name']);
        }

        return true;
    }

}

SpecFieldDoc.prototype['description'] = undefined;

SpecFieldDoc.prototype['jsonType'] = undefined;

SpecFieldDoc.prototype['name'] = undefined;

SpecFieldDoc.prototype['required'] = undefined;

export default SpecFieldDoc;
