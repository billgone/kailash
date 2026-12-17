import ApiClient from '../ApiClient';
import LatestHour from './LatestHour';

class UsageSummaryView {

    constructor() {

        UsageSummaryView.initialize(this);
    }

    static initialize(obj) {
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new UsageSummaryView();

            if (data.hasOwnProperty('acquireCount')) {
                obj['acquireCount'] = ApiClient.convertToType(data['acquireCount'], 'Number');
            }
            if (data.hasOwnProperty('acquireFailureCount')) {
                obj['acquireFailureCount'] = ApiClient.convertToType(data['acquireFailureCount'], 'Number');
            }
            if (data.hasOwnProperty('avgLifetimeMs')) {
                obj['avgLifetimeMs'] = ApiClient.convertToType(data['avgLifetimeMs'], 'Number');
            }
            if (data.hasOwnProperty('latestHour')) {
                obj['latestHour'] = LatestHour.constructFromObject(data['latestHour']);
            }
            if (data.hasOwnProperty('maxLifetimeMs')) {
                obj['maxLifetimeMs'] = ApiClient.convertToType(data['maxLifetimeMs'], 'Number');
            }
            if (data.hasOwnProperty('ownerUserId')) {
                obj['ownerUserId'] = ApiClient.convertToType(data['ownerUserId'], 'String');
            }
            if (data.hasOwnProperty('releaseCount')) {
                obj['releaseCount'] = ApiClient.convertToType(data['releaseCount'], 'Number');
            }
            if (data.hasOwnProperty('snapshotBytesTotal')) {
                obj['snapshotBytesTotal'] = ApiClient.convertToType(data['snapshotBytesTotal'], 'Number');
            }
            if (data.hasOwnProperty('snapshotCount')) {
                obj['snapshotCount'] = ApiClient.convertToType(data['snapshotCount'], 'Number');
            }
            if (data.hasOwnProperty('totalLifetimeMs')) {
                obj['totalLifetimeMs'] = ApiClient.convertToType(data['totalLifetimeMs'], 'Number');
            }
            if (data.hasOwnProperty('username')) {
                obj['username'] = ApiClient.convertToType(data['username'], 'String');
            }
        }
        return obj;
    }

    static validateJSON(data) {

        if (data['latestHour']) {
          LatestHour.validateJSON(data['latestHour']);
        }

        if (data['ownerUserId'] && !(typeof data['ownerUserId'] === 'string' || data['ownerUserId'] instanceof String)) {
            throw new Error("Expected the field `ownerUserId` to be a primitive type in the JSON string but got " + data['ownerUserId']);
        }

        if (data['username'] && !(typeof data['username'] === 'string' || data['username'] instanceof String)) {
            throw new Error("Expected the field `username` to be a primitive type in the JSON string but got " + data['username']);
        }

        return true;
    }

}

UsageSummaryView.prototype['acquireCount'] = undefined;

UsageSummaryView.prototype['acquireFailureCount'] = undefined;

UsageSummaryView.prototype['avgLifetimeMs'] = undefined;

UsageSummaryView.prototype['latestHour'] = undefined;

UsageSummaryView.prototype['maxLifetimeMs'] = undefined;

UsageSummaryView.prototype['ownerUserId'] = undefined;

UsageSummaryView.prototype['releaseCount'] = undefined;

UsageSummaryView.prototype['snapshotBytesTotal'] = undefined;

UsageSummaryView.prototype['snapshotCount'] = undefined;

UsageSummaryView.prototype['totalLifetimeMs'] = undefined;

UsageSummaryView.prototype['username'] = undefined;

export default UsageSummaryView;
