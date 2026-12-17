import ApiClient from '../ApiClient';

class AuditStatsBucket {

    constructor() {

        AuditStatsBucket.initialize(this);
    }

    static initialize(obj) {
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new AuditStatsBucket();

            if (data.hasOwnProperty('acquireCount')) {
                obj['acquireCount'] = ApiClient.convertToType(data['acquireCount'], 'Number');
            }
            if (data.hasOwnProperty('acquireFailureCount')) {
                obj['acquireFailureCount'] = ApiClient.convertToType(data['acquireFailureCount'], 'Number');
            }
            if (data.hasOwnProperty('avgLifetimeMs')) {
                obj['avgLifetimeMs'] = ApiClient.convertToType(data['avgLifetimeMs'], 'Number');
            }
            if (data.hasOwnProperty('bucketStart')) {
                obj['bucketStart'] = ApiClient.convertToType(data['bucketStart'], 'Date');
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

        return true;
    }

}

AuditStatsBucket.prototype['acquireCount'] = undefined;

AuditStatsBucket.prototype['acquireFailureCount'] = undefined;

AuditStatsBucket.prototype['avgLifetimeMs'] = undefined;

AuditStatsBucket.prototype['bucketStart'] = undefined;

AuditStatsBucket.prototype['maxLifetimeMs'] = undefined;

AuditStatsBucket.prototype['releaseCount'] = undefined;

AuditStatsBucket.prototype['totalLifetimeMs'] = undefined;

export default AuditStatsBucket;
