import ApiClient from '../ApiClient';

class SnapshotCreateRequest {

    constructor() {

        SnapshotCreateRequest.initialize(this);
    }

    static initialize(obj) {
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new SnapshotCreateRequest();

            if (data.hasOwnProperty('autoDeleteOnRelease')) {
                obj['autoDeleteOnRelease'] = ApiClient.convertToType(data['autoDeleteOnRelease'], 'Boolean');
            }
        }
        return obj;
    }

    static validateJSON(data) {

        return true;
    }

}

SnapshotCreateRequest.prototype['autoDeleteOnRelease'] = undefined;

export default SnapshotCreateRequest;
