import ApiClient from '../ApiClient';

class SlotStatsHourly {

    constructor() {

        SlotStatsHourly.initialize(this);
    }

    static initialize(obj) {
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new SlotStatsHourly();

            if (data.hasOwnProperty('agentId')) {
                obj['agentId'] = ApiClient.convertToType(data['agentId'], 'String');
            }
            if (data.hasOwnProperty('category')) {
                obj['category'] = ApiClient.convertToType(data['category'], 'String');
            }
            if (data.hasOwnProperty('docCountLastSum')) {
                obj['docCountLastSum'] = ApiClient.convertToType(data['docCountLastSum'], 'Number');
            }
            if (data.hasOwnProperty('docCountMax')) {
                obj['docCountMax'] = ApiClient.convertToType(data['docCountMax'], 'Number');
            }
            if (data.hasOwnProperty('hourBucket')) {
                obj['hourBucket'] = ApiClient.convertToType(data['hourBucket'], 'Date');
            }
            if (data.hasOwnProperty('owner')) {
                obj['owner'] = ApiClient.convertToType(data['owner'], 'String');
            }
            if (data.hasOwnProperty('sampleCount')) {
                obj['sampleCount'] = ApiClient.convertToType(data['sampleCount'], 'Number');
            }
            if (data.hasOwnProperty('slotCount')) {
                obj['slotCount'] = ApiClient.convertToType(data['slotCount'], 'Number');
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

        if (data['owner'] && !(typeof data['owner'] === 'string' || data['owner'] instanceof String)) {
            throw new Error("Expected the field `owner` to be a primitive type in the JSON string but got " + data['owner']);
        }

        if (data['tenantId'] && !(typeof data['tenantId'] === 'string' || data['tenantId'] instanceof String)) {
            throw new Error("Expected the field `tenantId` to be a primitive type in the JSON string but got " + data['tenantId']);
        }

        return true;
    }

}

SlotStatsHourly.prototype['agentId'] = undefined;

SlotStatsHourly.prototype['category'] = undefined;

SlotStatsHourly.prototype['docCountLastSum'] = undefined;

SlotStatsHourly.prototype['docCountMax'] = undefined;

SlotStatsHourly.prototype['hourBucket'] = undefined;

SlotStatsHourly.prototype['owner'] = undefined;

SlotStatsHourly.prototype['sampleCount'] = undefined;

SlotStatsHourly.prototype['slotCount'] = undefined;

SlotStatsHourly.prototype['tenantId'] = undefined;

export default SlotStatsHourly;
