import ApiClient from '../ApiClient';

class HealthProbe {

    constructor() {

        HealthProbe.initialize(this);
    }

    static initialize(obj) {
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new HealthProbe();

            if (data.hasOwnProperty('healthDetail')) {
                obj['healthDetail'] = ApiClient.convertToType(data['healthDetail'], 'String');
            }
            if (data.hasOwnProperty('probedAt')) {
                obj['probedAt'] = ApiClient.convertToType(data['probedAt'], 'Date');
            }
            if (data.hasOwnProperty('slotId')) {
                obj['slotId'] = ApiClient.convertToType(data['slotId'], 'String');
            }
            if (data.hasOwnProperty('status')) {
                obj['status'] = ApiClient.convertToType(data['status'], 'String');
            }
        }
        return obj;
    }

    static validateJSON(data) {

        if (data['healthDetail'] && !(typeof data['healthDetail'] === 'string' || data['healthDetail'] instanceof String)) {
            throw new Error("Expected the field `healthDetail` to be a primitive type in the JSON string but got " + data['healthDetail']);
        }

        if (data['slotId'] && !(typeof data['slotId'] === 'string' || data['slotId'] instanceof String)) {
            throw new Error("Expected the field `slotId` to be a primitive type in the JSON string but got " + data['slotId']);
        }

        if (data['status'] && !(typeof data['status'] === 'string' || data['status'] instanceof String)) {
            throw new Error("Expected the field `status` to be a primitive type in the JSON string but got " + data['status']);
        }

        return true;
    }

}

HealthProbe.prototype['healthDetail'] = undefined;

HealthProbe.prototype['probedAt'] = undefined;

HealthProbe.prototype['slotId'] = undefined;

HealthProbe.prototype['status'] = undefined;

HealthProbe['StatusEnum'] = {

    "ALLOCATING": "ALLOCATING",

    "ALLOCATED": "ALLOCATED",

    "PROVISIONING": "PROVISIONING",

    "PROVISIONED": "PROVISIONED",

    "FAILED": "FAILED",

    "RELEASING": "RELEASING",

    "SNAPSHOTTING": "SNAPSHOTTING",

    "RESTORING": "RESTORING"
};

export default HealthProbe;
