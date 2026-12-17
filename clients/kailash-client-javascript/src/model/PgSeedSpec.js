import ApiClient from '../ApiClient';

class PgSeedSpec {

    constructor() {

        PgSeedSpec.initialize(this);
    }

    static initialize(obj) {
        obj['category'] = 'postgresql';
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new PgSeedSpec();

            if (data.hasOwnProperty('category')) {
                obj['category'] = ApiClient.convertToType(data['category'], 'String');
            }
            if (data.hasOwnProperty('seedSql')) {
                obj['seedSql'] = ApiClient.convertToType(data['seedSql'], ['String']);
            }
        }
        return obj;
    }

    static validateJSON(data) {

        if (data['category'] && !(typeof data['category'] === 'string' || data['category'] instanceof String)) {
            throw new Error("Expected the field `category` to be a primitive type in the JSON string but got " + data['category']);
        }

        if (!Array.isArray(data['seedSql'])) {
            throw new Error("Expected the field `seedSql` to be an array in the JSON data but got " + data['seedSql']);
        }

        return true;
    }

}

PgSeedSpec.prototype['category'] = 'postgresql';

PgSeedSpec.prototype['seedSql'] = undefined;

export default PgSeedSpec;
