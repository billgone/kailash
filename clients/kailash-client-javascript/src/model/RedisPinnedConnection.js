import ApiClient from '../ApiClient';

class RedisPinnedConnection {

    constructor() {

        RedisPinnedConnection.initialize(this);
    }

    static initialize(obj) {
        obj['category'] = 'redis-pinned';
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new RedisPinnedConnection();

            if (data.hasOwnProperty('category')) {
                obj['category'] = ApiClient.convertToType(data['category'], 'String');
            }
            if (data.hasOwnProperty('db')) {
                obj['db'] = ApiClient.convertToType(data['db'], 'Number');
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

RedisPinnedConnection.prototype['category'] = 'redis-pinned';

RedisPinnedConnection.prototype['db'] = undefined;

RedisPinnedConnection.prototype['host'] = undefined;

RedisPinnedConnection.prototype['port'] = undefined;

RedisPinnedConnection.prototype['scheme'] = undefined;

export default RedisPinnedConnection;
