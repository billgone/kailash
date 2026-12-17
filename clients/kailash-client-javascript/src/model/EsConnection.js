import ApiClient from '../ApiClient';

class EsConnection {

    constructor() {

        EsConnection.initialize(this);
    }

    static initialize(obj) {
        obj['category'] = 'elasticsearch';
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new EsConnection();

            if (data.hasOwnProperty('category')) {
                obj['category'] = ApiClient.convertToType(data['category'], 'String');
            }
            if (data.hasOwnProperty('host')) {
                obj['host'] = ApiClient.convertToType(data['host'], 'String');
            }
            if (data.hasOwnProperty('port')) {
                obj['port'] = ApiClient.convertToType(data['port'], 'Number');
            }
            if (data.hasOwnProperty('scheme')) {
                obj['scheme'] = ApiClient.convertToType(data['scheme'], 'String');
            }
        }
        return obj;
    }

    static validateJSON(data) {

        if (data['category'] && !(typeof data['category'] === 'string' || data['category'] instanceof String)) {
            throw new Error("Expected the field `category` to be a primitive type in the JSON string but got " + data['category']);
        }

        if (data['host'] && !(typeof data['host'] === 'string' || data['host'] instanceof String)) {
            throw new Error("Expected the field `host` to be a primitive type in the JSON string but got " + data['host']);
        }

        if (data['scheme'] && !(typeof data['scheme'] === 'string' || data['scheme'] instanceof String)) {
            throw new Error("Expected the field `scheme` to be a primitive type in the JSON string but got " + data['scheme']);
        }

        return true;
    }

}

EsConnection.prototype['category'] = 'elasticsearch';

EsConnection.prototype['host'] = undefined;

EsConnection.prototype['port'] = undefined;

EsConnection.prototype['scheme'] = undefined;

export default EsConnection;
