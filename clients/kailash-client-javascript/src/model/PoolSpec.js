import ApiClient from '../ApiClient';

class PoolSpec {

    constructor() {

        PoolSpec.initialize(this);
    }

    static initialize(obj) {
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new PoolSpec();

            if (data.hasOwnProperty('empty')) {
                obj['empty'] = ApiClient.convertToType(data['empty'], 'Boolean');
            }
            if (data.hasOwnProperty('initialized')) {
                obj['initialized'] = ApiClient.convertToType(data['initialized'], 'Boolean');
            }
        }
        return obj;
    }

    static validateJSON(data) {

        return true;
    }

}

PoolSpec.prototype['empty'] = undefined;

PoolSpec.prototype['initialized'] = undefined;

export default PoolSpec;
