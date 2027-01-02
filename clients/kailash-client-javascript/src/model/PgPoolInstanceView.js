import ApiClient from '../ApiClient';

class PgPoolInstanceView {

    constructor() {

        PgPoolInstanceView.initialize(this);
    }

    static initialize(obj) {
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new PgPoolInstanceView();

            if (data.hasOwnProperty('capacity')) {
                obj['capacity'] = ApiClient.convertToType(data['capacity'], 'Number');
            }
            if (data.hasOwnProperty('instanceName')) {
                obj['instanceName'] = ApiClient.convertToType(data['instanceName'], 'String');
            }
            if (data.hasOwnProperty('lastError')) {
                obj['lastError'] = ApiClient.convertToType(data['lastError'], 'String');
            }
            if (data.hasOwnProperty('oldestWaitSeconds')) {
                obj['oldestWaitSeconds'] = ApiClient.convertToType(data['oldestWaitSeconds'], 'Number');
            }
            if (data.hasOwnProperty('poolCapacity')) {
                obj['poolCapacity'] = ApiClient.convertToType(data['poolCapacity'], 'Number');
            }
            if (data.hasOwnProperty('stateCounts')) {
                obj['stateCounts'] = ApiClient.convertToType(data['stateCounts'], {'String': 'Number'});
            }
        }
        return obj;
    }

    static validateJSON(data) {

        if (data['instanceName'] && !(typeof data['instanceName'] === 'string' || data['instanceName'] instanceof String)) {
            throw new Error("Expected the field `instanceName` to be a primitive type in the JSON string but got " + data['instanceName']);
        }

        if (data['lastError'] && !(typeof data['lastError'] === 'string' || data['lastError'] instanceof String)) {
            throw new Error("Expected the field `lastError` to be a primitive type in the JSON string but got " + data['lastError']);
        }

        return true;
    }

}

PgPoolInstanceView.prototype['capacity'] = undefined;

PgPoolInstanceView.prototype['instanceName'] = undefined;

PgPoolInstanceView.prototype['lastError'] = undefined;

PgPoolInstanceView.prototype['oldestWaitSeconds'] = undefined;

PgPoolInstanceView.prototype['poolCapacity'] = undefined;

PgPoolInstanceView.prototype['stateCounts'] = undefined;

export default PgPoolInstanceView;
