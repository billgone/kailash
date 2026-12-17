import ApiClient from '../ApiClient';

class MysqlSeedSpec {

    constructor() {

        MysqlSeedSpec.initialize(this);
    }

    static initialize(obj) {
        obj['category'] = 'mysql';
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new MysqlSeedSpec();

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

MysqlSeedSpec.prototype['category'] = 'mysql';

MysqlSeedSpec.prototype['seedSql'] = undefined;

export default MysqlSeedSpec;
