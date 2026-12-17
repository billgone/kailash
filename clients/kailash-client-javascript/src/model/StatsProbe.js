import ApiClient from '../ApiClient';

class StatsProbe {

    constructor() {

        StatsProbe.initialize(this);
    }

    static initialize(obj) {
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new StatsProbe();

            if (data.hasOwnProperty('docCount')) {
                obj['docCount'] = ApiClient.convertToType(data['docCount'], 'Number');
            }
            if (data.hasOwnProperty('extra')) {
                obj['extra'] = ApiClient.convertToType(data['extra'], {'String': Object});
            }
            if (data.hasOwnProperty('sizeBytes')) {
                obj['sizeBytes'] = ApiClient.convertToType(data['sizeBytes'], 'String');
            }
            if (data.hasOwnProperty('slotId')) {
                obj['slotId'] = ApiClient.convertToType(data['slotId'], 'String');
            }
        }
        return obj;
    }

    static validateJSON(data) {

        if (data['sizeBytes'] && !(typeof data['sizeBytes'] === 'string' || data['sizeBytes'] instanceof String)) {
            throw new Error("Expected the field `sizeBytes` to be a primitive type in the JSON string but got " + data['sizeBytes']);
        }

        if (data['slotId'] && !(typeof data['slotId'] === 'string' || data['slotId'] instanceof String)) {
            throw new Error("Expected the field `slotId` to be a primitive type in the JSON string but got " + data['slotId']);
        }

        return true;
    }

}

StatsProbe.prototype['docCount'] = undefined;

StatsProbe.prototype['extra'] = undefined;

StatsProbe.prototype['sizeBytes'] = undefined;

StatsProbe.prototype['slotId'] = undefined;

export default StatsProbe;
