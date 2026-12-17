import ApiClient from '../ApiClient';
import SeedEntry from './SeedEntry';

class RedisPinnedSeedSpec {

    constructor() {

        RedisPinnedSeedSpec.initialize(this);
    }

    static initialize(obj) {
        obj['category'] = 'redis-pinned';
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new RedisPinnedSeedSpec();

            if (data.hasOwnProperty('category')) {
                obj['category'] = ApiClient.convertToType(data['category'], 'String');
            }
            if (data.hasOwnProperty('entries')) {
                obj['entries'] = ApiClient.convertToType(data['entries'], [SeedEntry]);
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
                SeedEntry.validateJSON(item);
            };
        }

        return true;
    }

}

RedisPinnedSeedSpec.prototype['category'] = 'redis-pinned';

RedisPinnedSeedSpec.prototype['entries'] = undefined;

export default RedisPinnedSeedSpec;
