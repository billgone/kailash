import ApiClient from '../ApiClient';

class SeedEntry {

    constructor() {

        SeedEntry.initialize(this);
    }

    static initialize(obj) {
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new SeedEntry();

            if (data.hasOwnProperty('key')) {
                obj['key'] = ApiClient.convertToType(data['key'], 'String');
            }
            if (data.hasOwnProperty('ttlSeconds')) {
                obj['ttlSeconds'] = ApiClient.convertToType(data['ttlSeconds'], 'Number');
            }
            if (data.hasOwnProperty('value')) {
                obj['value'] = ApiClient.convertToType(data['value'], 'Blob');
            }
        }
        return obj;
    }

    static validateJSON(data) {

        if (data['key'] && !(typeof data['key'] === 'string' || data['key'] instanceof String)) {
            throw new Error("Expected the field `key` to be a primitive type in the JSON string but got " + data['key']);
        }

        return true;
    }

}

SeedEntry.prototype['key'] = undefined;

SeedEntry.prototype['ttlSeconds'] = undefined;

SeedEntry.prototype['value'] = undefined;

export default SeedEntry;
