import ApiClient from '../ApiClient';
import SlotSpec from './SlotSpec';

class AcquireRequest {

    constructor(spec) {

        AcquireRequest.initialize(this, spec);
    }

    static initialize(obj, spec) {
        obj['spec'] = spec;
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new AcquireRequest();

            if (data.hasOwnProperty('clientId')) {
                obj['clientId'] = ApiClient.convertToType(data['clientId'], 'String');
            }
            if (data.hasOwnProperty('idempotencyKey')) {
                obj['idempotencyKey'] = ApiClient.convertToType(data['idempotencyKey'], 'String');
            }
            if (data.hasOwnProperty('snapshotId')) {
                obj['snapshotId'] = ApiClient.convertToType(data['snapshotId'], 'String');
            }
            if (data.hasOwnProperty('spec')) {
                obj['spec'] = SlotSpec.constructFromObject(data['spec']);
            }
            if (data.hasOwnProperty('whenFull')) {
                obj['whenFull'] = ApiClient.convertToType(data['whenFull'], 'String');
            }
        }
        return obj;
    }

    static validateJSON(data) {

        for (const property of AcquireRequest.RequiredProperties) {
            if (!data.hasOwnProperty(property)) {
                throw new Error("The required field `" + property + "` is not found in the JSON data: " + JSON.stringify(data));
            }
        }

        if (data['clientId'] && !(typeof data['clientId'] === 'string' || data['clientId'] instanceof String)) {
            throw new Error("Expected the field `clientId` to be a primitive type in the JSON string but got " + data['clientId']);
        }

        if (data['idempotencyKey'] && !(typeof data['idempotencyKey'] === 'string' || data['idempotencyKey'] instanceof String)) {
            throw new Error("Expected the field `idempotencyKey` to be a primitive type in the JSON string but got " + data['idempotencyKey']);
        }

        if (data['snapshotId'] && !(typeof data['snapshotId'] === 'string' || data['snapshotId'] instanceof String)) {
            throw new Error("Expected the field `snapshotId` to be a primitive type in the JSON string but got " + data['snapshotId']);
        }

        if (data['spec']) {
          SlotSpec.validateJSON(data['spec']);
        }

        if (data['whenFull'] && !(typeof data['whenFull'] === 'string' || data['whenFull'] instanceof String)) {
            throw new Error("Expected the field `whenFull` to be a primitive type in the JSON string but got " + data['whenFull']);
        }

        return true;
    }

}

AcquireRequest.RequiredProperties = ["spec"];

AcquireRequest.prototype['clientId'] = undefined;

AcquireRequest.prototype['idempotencyKey'] = undefined;

AcquireRequest.prototype['snapshotId'] = undefined;

AcquireRequest.prototype['spec'] = undefined;

AcquireRequest.prototype['whenFull'] = undefined;

AcquireRequest['WhenFullEnum'] = {

    "FAIL_FAST": "FAIL_FAST",

    "WAIT": "WAIT"
};

export default AcquireRequest;
