import ApiClient from '../ApiClient';
import AuditStatsBucket from './AuditStatsBucket';

class AuditStatsGroup {

    constructor() {

        AuditStatsGroup.initialize(this);
    }

    static initialize(obj) {
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new AuditStatsGroup();

            if (data.hasOwnProperty('acquireCount')) {
                obj['acquireCount'] = ApiClient.convertToType(data['acquireCount'], 'Number');
            }
            if (data.hasOwnProperty('acquireFailureCount')) {
                obj['acquireFailureCount'] = ApiClient.convertToType(data['acquireFailureCount'], 'Number');
            }
            if (data.hasOwnProperty('avgLifetimeMs')) {
                obj['avgLifetimeMs'] = ApiClient.convertToType(data['avgLifetimeMs'], 'Number');
            }
            if (data.hasOwnProperty('buckets')) {
                obj['buckets'] = ApiClient.convertToType(data['buckets'], [AuditStatsBucket]);
            }
            if (data.hasOwnProperty('key')) {
                obj['key'] = ApiClient.convertToType(data['key'], 'String');
            }
            if (data.hasOwnProperty('maxLifetimeMs')) {
                obj['maxLifetimeMs'] = ApiClient.convertToType(data['maxLifetimeMs'], 'Number');
            }
            if (data.hasOwnProperty('releaseCount')) {
                obj['releaseCount'] = ApiClient.convertToType(data['releaseCount'], 'Number');
            }
            if (data.hasOwnProperty('totalLifetimeMs')) {
                obj['totalLifetimeMs'] = ApiClient.convertToType(data['totalLifetimeMs'], 'Number');
            }
        }
        return obj;
    }

    static validateJSON(data) {
        if (data['buckets']) {

            if (!Array.isArray(data['buckets'])) {
                throw new Error("Expected the field `buckets` to be an array in the JSON data but got " + data['buckets']);
            }

            for (const item of data['buckets']) {
                AuditStatsBucket.validateJSON(item);
            };
        }

        if (data['key'] && !(typeof data['key'] === 'string' || data['key'] instanceof String)) {
            throw new Error("Expected the field `key` to be a primitive type in the JSON string but got " + data['key']);
        }

        return true;
    }

}

AuditStatsGroup.prototype['acquireCount'] = undefined;

AuditStatsGroup.prototype['acquireFailureCount'] = undefined;

AuditStatsGroup.prototype['avgLifetimeMs'] = undefined;

AuditStatsGroup.prototype['buckets'] = undefined;

AuditStatsGroup.prototype['key'] = undefined;

AuditStatsGroup.prototype['maxLifetimeMs'] = undefined;

AuditStatsGroup.prototype['releaseCount'] = undefined;

AuditStatsGroup.prototype['totalLifetimeMs'] = undefined;

export default AuditStatsGroup;
