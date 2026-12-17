import ApiClient from '../ApiClient';
import BindingDecl from './BindingDecl';
import ExchangeDecl from './ExchangeDecl';
import QueueDecl from './QueueDecl';

class RabbitmqSeedSpec {

    constructor() {

        RabbitmqSeedSpec.initialize(this);
    }

    static initialize(obj) {
        obj['category'] = 'rabbitmq';
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new RabbitmqSeedSpec();

            if (data.hasOwnProperty('bindings')) {
                obj['bindings'] = ApiClient.convertToType(data['bindings'], [BindingDecl]);
            }
            if (data.hasOwnProperty('category')) {
                obj['category'] = ApiClient.convertToType(data['category'], 'String');
            }
            if (data.hasOwnProperty('exchanges')) {
                obj['exchanges'] = ApiClient.convertToType(data['exchanges'], [ExchangeDecl]);
            }
            if (data.hasOwnProperty('queues')) {
                obj['queues'] = ApiClient.convertToType(data['queues'], [QueueDecl]);
            }
        }
        return obj;
    }

    static validateJSON(data) {
        if (data['bindings']) {

            if (!Array.isArray(data['bindings'])) {
                throw new Error("Expected the field `bindings` to be an array in the JSON data but got " + data['bindings']);
            }

            for (const item of data['bindings']) {
                BindingDecl.validateJSON(item);
            };
        }

        if (data['category'] && !(typeof data['category'] === 'string' || data['category'] instanceof String)) {
            throw new Error("Expected the field `category` to be a primitive type in the JSON string but got " + data['category']);
        }
        if (data['exchanges']) {

            if (!Array.isArray(data['exchanges'])) {
                throw new Error("Expected the field `exchanges` to be an array in the JSON data but got " + data['exchanges']);
            }

            for (const item of data['exchanges']) {
                ExchangeDecl.validateJSON(item);
            };
        }
        if (data['queues']) {

            if (!Array.isArray(data['queues'])) {
                throw new Error("Expected the field `queues` to be an array in the JSON data but got " + data['queues']);
            }

            for (const item of data['queues']) {
                QueueDecl.validateJSON(item);
            };
        }

        return true;
    }

}

RabbitmqSeedSpec.prototype['bindings'] = undefined;

RabbitmqSeedSpec.prototype['category'] = 'rabbitmq';

RabbitmqSeedSpec.prototype['exchanges'] = undefined;

RabbitmqSeedSpec.prototype['queues'] = undefined;

export default RabbitmqSeedSpec;
