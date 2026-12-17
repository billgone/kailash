import ApiClient from '../ApiClient';
import AuditStatsGroup from './AuditStatsGroup';

class AuditStatsResult {

    constructor() {

        AuditStatsResult.initialize(this);
    }

    static initialize(obj) {
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new AuditStatsResult();

            if (data.hasOwnProperty('from')) {
                obj['from'] = ApiClient.convertToType(data['from'], 'Date');
            }
            if (data.hasOwnProperty('granularity')) {
                obj['granularity'] = ApiClient.convertToType(data['granularity'], 'String');
            }
            if (data.hasOwnProperty('groupBy')) {
                obj['groupBy'] = ApiClient.convertToType(data['groupBy'], 'String');
            }
            if (data.hasOwnProperty('groups')) {
                obj['groups'] = ApiClient.convertToType(data['groups'], [AuditStatsGroup]);
            }
            if (data.hasOwnProperty('to')) {
                obj['to'] = ApiClient.convertToType(data['to'], 'Date');
            }
        }
        return obj;
    }

    static validateJSON(data) {

        if (data['granularity'] && !(typeof data['granularity'] === 'string' || data['granularity'] instanceof String)) {
            throw new Error("Expected the field `granularity` to be a primitive type in the JSON string but got " + data['granularity']);
        }

        if (data['groupBy'] && !(typeof data['groupBy'] === 'string' || data['groupBy'] instanceof String)) {
            throw new Error("Expected the field `groupBy` to be a primitive type in the JSON string but got " + data['groupBy']);
        }
        if (data['groups']) {

            if (!Array.isArray(data['groups'])) {
                throw new Error("Expected the field `groups` to be an array in the JSON data but got " + data['groups']);
            }

            for (const item of data['groups']) {
                AuditStatsGroup.validateJSON(item);
            };
        }

        return true;
    }

}

AuditStatsResult.prototype['from'] = undefined;

AuditStatsResult.prototype['granularity'] = undefined;

AuditStatsResult.prototype['groupBy'] = undefined;

AuditStatsResult.prototype['groups'] = undefined;

AuditStatsResult.prototype['to'] = undefined;

AuditStatsResult['GranularityEnum'] = {

    "HOUR": "HOUR",

    "DAY": "DAY"
};

export default AuditStatsResult;
