import ApiClient from '../ApiClient';
import CategoryDataVolume from './CategoryDataVolume';

class LatestHour {

    constructor() {

        LatestHour.initialize(this);
    }

    static initialize(obj) {
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new LatestHour();

            if (data.hasOwnProperty('categories')) {
                obj['categories'] = ApiClient.convertToType(data['categories'], [CategoryDataVolume]);
            }
            if (data.hasOwnProperty('hourBucket')) {
                obj['hourBucket'] = ApiClient.convertToType(data['hourBucket'], 'Date');
            }
        }
        return obj;
    }

    static validateJSON(data) {
        if (data['categories']) {

            if (!Array.isArray(data['categories'])) {
                throw new Error("Expected the field `categories` to be an array in the JSON data but got " + data['categories']);
            }

            for (const item of data['categories']) {
                CategoryDataVolume.validateJSON(item);
            };
        }

        return true;
    }

}

LatestHour.prototype['categories'] = undefined;

LatestHour.prototype['hourBucket'] = undefined;

export default LatestHour;
