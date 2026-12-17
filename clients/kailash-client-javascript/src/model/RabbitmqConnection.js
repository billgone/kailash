import ApiClient from '../ApiClient';

class RabbitmqConnection {

    constructor() {

        RabbitmqConnection.initialize(this);
    }

    static initialize(obj) {
        obj['category'] = 'rabbitmq';
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new RabbitmqConnection();

            if (data.hasOwnProperty('category')) {
                obj['category'] = ApiClient.convertToType(data['category'], 'String');
            }
            if (data.hasOwnProperty('host')) {
                obj['host'] = ApiClient.convertToType(data['host'], 'String');
            }
            if (data.hasOwnProperty('managementUrl')) {
                obj['managementUrl'] = ApiClient.convertToType(data['managementUrl'], 'String');
            }
            if (data.hasOwnProperty('port')) {
                obj['port'] = ApiClient.convertToType(data['port'], 'Number');
            }
            if (data.hasOwnProperty('scheme')) {
                obj['scheme'] = ApiClient.convertToType(data['scheme'], 'String');
            }
            if (data.hasOwnProperty('vhost')) {
                obj['vhost'] = ApiClient.convertToType(data['vhost'], 'String');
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

        if (data['managementUrl'] && !(typeof data['managementUrl'] === 'string' || data['managementUrl'] instanceof String)) {
            throw new Error("Expected the field `managementUrl` to be a primitive type in the JSON string but got " + data['managementUrl']);
        }

        if (data['scheme'] && !(typeof data['scheme'] === 'string' || data['scheme'] instanceof String)) {
            throw new Error("Expected the field `scheme` to be a primitive type in the JSON string but got " + data['scheme']);
        }

        if (data['vhost'] && !(typeof data['vhost'] === 'string' || data['vhost'] instanceof String)) {
            throw new Error("Expected the field `vhost` to be a primitive type in the JSON string but got " + data['vhost']);
        }

        return true;
    }

}

RabbitmqConnection.prototype['category'] = 'rabbitmq';

RabbitmqConnection.prototype['host'] = undefined;

RabbitmqConnection.prototype['managementUrl'] = undefined;

RabbitmqConnection.prototype['port'] = undefined;

RabbitmqConnection.prototype['scheme'] = undefined;

RabbitmqConnection.prototype['vhost'] = undefined;

export default RabbitmqConnection;
