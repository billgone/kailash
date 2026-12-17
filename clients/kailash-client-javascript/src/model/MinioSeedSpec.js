import ApiClient from '../ApiClient';
import Entry from './Entry';

class MinioSeedSpec {

    constructor() {

        MinioSeedSpec.initialize(this);
    }

    static initialize(obj) {
        obj['category'] = 'minio';
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new MinioSeedSpec();

            if (data.hasOwnProperty('category')) {
                obj['category'] = ApiClient.convertToType(data['category'], 'String');
            }
            if (data.hasOwnProperty('entries')) {
                obj['entries'] = ApiClient.convertToType(data['entries'], [Entry]);
            }
        }
        return obj;
    }

    static validateJSON(data) {

        if (data['category'] && !(typeof data['category'] === 'string' || data['category'] instanceof String)) {
            throw new Error("Expected the field `category` to be a primitive type in the JSON string but got " + data['category']);
        }
        if (data['entries']) {

            if (!Array.isArray(data['entries'])) {
                throw new Error("Expected the field `entries` to be an array in the JSON data but got " + data['entries']);
            }

            for (const item of data['entries']) {
                Entry.validateJSON(item);
            };
        }

        return true;
    }

}

MinioSeedSpec.prototype['category'] = 'minio';

MinioSeedSpec.prototype['entries'] = undefined;

export default MinioSeedSpec;
