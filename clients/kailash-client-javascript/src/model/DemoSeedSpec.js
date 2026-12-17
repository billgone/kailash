import ApiClient from '../ApiClient';

class DemoSeedSpec {

    constructor() {

        DemoSeedSpec.initialize(this);
    }

    static initialize(obj) {
        obj['category'] = 'demo';
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new DemoSeedSpec();

            if (data.hasOwnProperty('category')) {
                obj['category'] = ApiClient.convertToType(data['category'], 'String');
            }
            if (data.hasOwnProperty('entries')) {
                obj['entries'] = ApiClient.convertToType(data['entries'], ['String']);
            }
        }
        return obj;
    }

    static validateJSON(data) {

        if (data['category'] && !(typeof data['category'] === 'string' || data['category'] instanceof String)) {
            throw new Error("Expected the field `category` to be a primitive type in the JSON string but got " + data['category']);
        }

        if (!Array.isArray(data['entries'])) {
            throw new Error("Expected the field `entries` to be an array in the JSON data but got " + data['entries']);
        }

        return true;
    }

}

DemoSeedSpec.prototype['category'] = 'demo';

DemoSeedSpec.prototype['entries'] = undefined;

export default DemoSeedSpec;
