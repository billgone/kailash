import ApiClient from '../ApiClient';

class EsSeedSpec {

    constructor() {

        EsSeedSpec.initialize(this);
    }

    static initialize(obj) {
        obj['category'] = 'elasticsearch';
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new EsSeedSpec();

            if (data.hasOwnProperty('category')) {
                obj['category'] = ApiClient.convertToType(data['category'], 'String');
            }
            if (data.hasOwnProperty('seedDocs')) {
                obj['seedDocs'] = ApiClient.convertToType(data['seedDocs'], [{'String': Object}]);
            }
        }
        return obj;
    }

    static validateJSON(data) {

        if (data['category'] && !(typeof data['category'] === 'string' || data['category'] instanceof String)) {
            throw new Error("Expected the field `category` to be a primitive type in the JSON string but got " + data['category']);
        }

        if (!Array.isArray(data['seedDocs'])) {
            throw new Error("Expected the field `seedDocs` to be an array in the JSON data but got " + data['seedDocs']);
        }

        return true;
    }

}

EsSeedSpec.prototype['category'] = 'elasticsearch';

EsSeedSpec.prototype['seedDocs'] = undefined;

export default EsSeedSpec;
