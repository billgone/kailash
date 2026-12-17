import ApiClient from '../ApiClient';

class PgConnection {

    constructor() {

        PgConnection.initialize(this);
    }

    static initialize(obj) {
        obj['category'] = 'postgresql';
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new PgConnection();

            if (data.hasOwnProperty('category')) {
                obj['category'] = ApiClient.convertToType(data['category'], 'String');
            }
            if (data.hasOwnProperty('database')) {
                obj['database'] = ApiClient.convertToType(data['database'], 'String');
            }
            if (data.hasOwnProperty('host')) {
                obj['host'] = ApiClient.convertToType(data['host'], 'String');
            }
            if (data.hasOwnProperty('parameters')) {
                obj['parameters'] = ApiClient.convertToType(data['parameters'], {'String': 'String'});
            }
            if (data.hasOwnProperty('port')) {
                obj['port'] = ApiClient.convertToType(data['port'], 'Number');
            }
            if (data.hasOwnProperty('scheme')) {
                obj['scheme'] = ApiClient.convertToType(data['scheme'], 'String');
            }
            if (data.hasOwnProperty('searchPath')) {
                obj['searchPath'] = ApiClient.convertToType(data['searchPath'], 'String');
            }
        }
        return obj;
    }

    static validateJSON(data) {

        if (data['category'] && !(typeof data['category'] === 'string' || data['category'] instanceof String)) {
            throw new Error("Expected the field `category` to be a primitive type in the JSON string but got " + data['category']);
        }

        if (data['database'] && !(typeof data['database'] === 'string' || data['database'] instanceof String)) {
            throw new Error("Expected the field `database` to be a primitive type in the JSON string but got " + data['database']);
        }

        if (data['host'] && !(typeof data['host'] === 'string' || data['host'] instanceof String)) {
            throw new Error("Expected the field `host` to be a primitive type in the JSON string but got " + data['host']);
        }

        if (data['scheme'] && !(typeof data['scheme'] === 'string' || data['scheme'] instanceof String)) {
            throw new Error("Expected the field `scheme` to be a primitive type in the JSON string but got " + data['scheme']);
        }

        if (data['searchPath'] && !(typeof data['searchPath'] === 'string' || data['searchPath'] instanceof String)) {
            throw new Error("Expected the field `searchPath` to be a primitive type in the JSON string but got " + data['searchPath']);
        }

        return true;
    }

}

PgConnection.prototype['category'] = 'postgresql';

PgConnection.prototype['database'] = undefined;

PgConnection.prototype['host'] = undefined;

PgConnection.prototype['parameters'] = undefined;

PgConnection.prototype['port'] = undefined;

PgConnection.prototype['scheme'] = undefined;

PgConnection.prototype['searchPath'] = undefined;

export default PgConnection;
