import ApiClient from '../ApiClient';
import SeedSpec from './SeedSpec';

class ProvisionRequest {

    constructor() {

        ProvisionRequest.initialize(this);
    }

    static initialize(obj) {
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new ProvisionRequest();

            if (data.hasOwnProperty('spec')) {
                obj['spec'] = SeedSpec.constructFromObject(data['spec']);
            }
        }
        return obj;
    }

    static validateJSON(data) {

        if (data['spec']) {
          SeedSpec.validateJSON(data['spec']);
        }

        return true;
    }

}

ProvisionRequest.prototype['spec'] = undefined;

export default ProvisionRequest;
