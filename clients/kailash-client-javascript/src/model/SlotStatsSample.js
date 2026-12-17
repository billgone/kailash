import ApiClient from '../ApiClient';
import JsonNode from './JsonNode';

class SlotStatsSample {

    constructor() {

        SlotStatsSample.initialize(this);
    }

    static initialize(obj) {
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new SlotStatsSample();

            if (data.hasOwnProperty('agentId')) {
                obj['agentId'] = ApiClient.convertToType(data['agentId'], 'String');
            }
            if (data.hasOwnProperty('category')) {
                obj['category'] = ApiClient.convertToType(data['category'], 'String');
            }
            if (data.hasOwnProperty('docCount')) {
                obj['docCount'] = ApiClient.convertToType(data['docCount'], 'Number');
            }
            if (data.hasOwnProperty('extra')) {
                obj['extra'] = JsonNode.constructFromObject(data['extra']);
            }
            if (data.hasOwnProperty('owner')) {
                obj['owner'] = ApiClient.convertToType(data['owner'], 'String');
            }
            if (data.hasOwnProperty('sampledAt')) {
                obj['sampledAt'] = ApiClient.convertToType(data['sampledAt'], 'Date');
            }
            if (data.hasOwnProperty('sizeBytes')) {
                obj['sizeBytes'] = ApiClient.convertToType(data['sizeBytes'], 'String');
            }
            if (data.hasOwnProperty('slotId')) {
                obj['slotId'] = ApiClient.convertToType(data['slotId'], 'String');
            }
            if (data.hasOwnProperty('tenantId')) {
                obj['tenantId'] = ApiClient.convertToType(data['tenantId'], 'String');
            }
        }
        return obj;
    }

    static validateJSON(data) {

        if (data['agentId'] && !(typeof data['agentId'] === 'string' || data['agentId'] instanceof String)) {
            throw new Error("Expected the field `agentId` to be a primitive type in the JSON string but got " + data['agentId']);
        }

        if (data['category'] && !(typeof data['category'] === 'string' || data['category'] instanceof String)) {
            throw new Error("Expected the field `category` to be a primitive type in the JSON string but got " + data['category']);
        }

        if (data['extra']) {
          JsonNode.validateJSON(data['extra']);
        }

        if (data['owner'] && !(typeof data['owner'] === 'string' || data['owner'] instanceof String)) {
            throw new Error("Expected the field `owner` to be a primitive type in the JSON string but got " + data['owner']);
        }

        if (data['sizeBytes'] && !(typeof data['sizeBytes'] === 'string' || data['sizeBytes'] instanceof String)) {
            throw new Error("Expected the field `sizeBytes` to be a primitive type in the JSON string but got " + data['sizeBytes']);
        }

        if (data['slotId'] && !(typeof data['slotId'] === 'string' || data['slotId'] instanceof String)) {
            throw new Error("Expected the field `slotId` to be a primitive type in the JSON string but got " + data['slotId']);
        }

        if (data['tenantId'] && !(typeof data['tenantId'] === 'string' || data['tenantId'] instanceof String)) {
            throw new Error("Expected the field `tenantId` to be a primitive type in the JSON string but got " + data['tenantId']);
        }

        return true;
    }

}

SlotStatsSample.prototype['agentId'] = undefined;

SlotStatsSample.prototype['category'] = undefined;

SlotStatsSample.prototype['docCount'] = undefined;

SlotStatsSample.prototype['extra'] = undefined;

SlotStatsSample.prototype['owner'] = undefined;

SlotStatsSample.prototype['sampledAt'] = undefined;

SlotStatsSample.prototype['sizeBytes'] = undefined;

SlotStatsSample.prototype['slotId'] = undefined;

SlotStatsSample.prototype['tenantId'] = undefined;

export default SlotStatsSample;
