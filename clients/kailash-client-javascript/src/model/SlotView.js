import ApiClient from '../ApiClient';
import ResourceConnection from './ResourceConnection';
import SlotCredentials from './SlotCredentials';

class SlotView {

    constructor(expiresAt, resourceName, slotId) {

        SlotView.initialize(this, expiresAt, resourceName, slotId);
    }

    static initialize(obj, expiresAt, resourceName, slotId) {
        obj['expiresAt'] = expiresAt;
        obj['resourceName'] = resourceName;
        obj['slotId'] = slotId;
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new SlotView();

            if (data.hasOwnProperty('callerApp')) {
                obj['callerApp'] = ApiClient.convertToType(data['callerApp'], 'String');
            }
            if (data.hasOwnProperty('callerRun')) {
                obj['callerRun'] = ApiClient.convertToType(data['callerRun'], 'String');
            }
            if (data.hasOwnProperty('category')) {
                obj['category'] = ApiClient.convertToType(data['category'], 'String');
            }
            if (data.hasOwnProperty('connection')) {
                obj['connection'] = ResourceConnection.constructFromObject(data['connection']);
            }
            if (data.hasOwnProperty('createdAt')) {
                obj['createdAt'] = ApiClient.convertToType(data['createdAt'], 'Date');
            }
            if (data.hasOwnProperty('credentials')) {
                obj['credentials'] = SlotCredentials.constructFromObject(data['credentials']);
            }
            if (data.hasOwnProperty('expiresAt')) {
                obj['expiresAt'] = ApiClient.convertToType(data['expiresAt'], 'Date');
            }
            if (data.hasOwnProperty('ownerNickName')) {
                obj['ownerNickName'] = ApiClient.convertToType(data['ownerNickName'], 'String');
            }
            if (data.hasOwnProperty('ownerUsername')) {
                obj['ownerUsername'] = ApiClient.convertToType(data['ownerUsername'], 'String');
            }
            if (data.hasOwnProperty('provider')) {
                obj['provider'] = ApiClient.convertToType(data['provider'], 'Boolean');
            }
            if (data.hasOwnProperty('resourceName')) {
                obj['resourceName'] = ApiClient.convertToType(data['resourceName'], 'String');
            }
            if (data.hasOwnProperty('site')) {
                obj['site'] = ApiClient.convertToType(data['site'], 'String');
            }
            if (data.hasOwnProperty('slotId')) {
                obj['slotId'] = ApiClient.convertToType(data['slotId'], 'String');
            }
            if (data.hasOwnProperty('status')) {
                obj['status'] = ApiClient.convertToType(data['status'], 'String');
            }
            if (data.hasOwnProperty('tenantId')) {
                obj['tenantId'] = ApiClient.convertToType(data['tenantId'], 'String');
            }
            if (data.hasOwnProperty('urls')) {
                obj['urls'] = ApiClient.convertToType(data['urls'], {'String': 'String'});
            }
        }
        return obj;
    }

    static validateJSON(data) {

        for (const property of SlotView.RequiredProperties) {
            if (!data.hasOwnProperty(property)) {
                throw new Error("The required field `" + property + "` is not found in the JSON data: " + JSON.stringify(data));
            }
        }

        if (data['callerApp'] && !(typeof data['callerApp'] === 'string' || data['callerApp'] instanceof String)) {
            throw new Error("Expected the field `callerApp` to be a primitive type in the JSON string but got " + data['callerApp']);
        }

        if (data['callerRun'] && !(typeof data['callerRun'] === 'string' || data['callerRun'] instanceof String)) {
            throw new Error("Expected the field `callerRun` to be a primitive type in the JSON string but got " + data['callerRun']);
        }

        if (data['category'] && !(typeof data['category'] === 'string' || data['category'] instanceof String)) {
            throw new Error("Expected the field `category` to be a primitive type in the JSON string but got " + data['category']);
        }

        if (data['connection']) {
          ResourceConnection.validateJSON(data['connection']);
        }

        if (data['credentials']) {
          SlotCredentials.validateJSON(data['credentials']);
        }

        if (data['ownerNickName'] && !(typeof data['ownerNickName'] === 'string' || data['ownerNickName'] instanceof String)) {
            throw new Error("Expected the field `ownerNickName` to be a primitive type in the JSON string but got " + data['ownerNickName']);
        }

        if (data['ownerUsername'] && !(typeof data['ownerUsername'] === 'string' || data['ownerUsername'] instanceof String)) {
            throw new Error("Expected the field `ownerUsername` to be a primitive type in the JSON string but got " + data['ownerUsername']);
        }

        if (data['resourceName'] && !(typeof data['resourceName'] === 'string' || data['resourceName'] instanceof String)) {
            throw new Error("Expected the field `resourceName` to be a primitive type in the JSON string but got " + data['resourceName']);
        }

        if (data['site'] && !(typeof data['site'] === 'string' || data['site'] instanceof String)) {
            throw new Error("Expected the field `site` to be a primitive type in the JSON string but got " + data['site']);
        }

        if (data['slotId'] && !(typeof data['slotId'] === 'string' || data['slotId'] instanceof String)) {
            throw new Error("Expected the field `slotId` to be a primitive type in the JSON string but got " + data['slotId']);
        }

        if (data['status'] && !(typeof data['status'] === 'string' || data['status'] instanceof String)) {
            throw new Error("Expected the field `status` to be a primitive type in the JSON string but got " + data['status']);
        }

        if (data['tenantId'] && !(typeof data['tenantId'] === 'string' || data['tenantId'] instanceof String)) {
            throw new Error("Expected the field `tenantId` to be a primitive type in the JSON string but got " + data['tenantId']);
        }

        return true;
    }

}

SlotView.RequiredProperties = ["expiresAt", "resourceName", "slotId"];

SlotView.prototype['callerApp'] = undefined;

SlotView.prototype['callerRun'] = undefined;

SlotView.prototype['category'] = undefined;

SlotView.prototype['connection'] = undefined;

SlotView.prototype['createdAt'] = undefined;

SlotView.prototype['credentials'] = undefined;

SlotView.prototype['expiresAt'] = undefined;

SlotView.prototype['ownerNickName'] = undefined;

SlotView.prototype['ownerUsername'] = undefined;

SlotView.prototype['provider'] = undefined;

SlotView.prototype['resourceName'] = undefined;

SlotView.prototype['site'] = undefined;

SlotView.prototype['slotId'] = undefined;

SlotView.prototype['status'] = undefined;

SlotView.prototype['tenantId'] = undefined;

SlotView.prototype['urls'] = undefined;

SlotView['StatusEnum'] = {

    "ALLOCATING": "ALLOCATING",

    "ALLOCATED": "ALLOCATED",

    "PROVISIONING": "PROVISIONING",

    "PROVISIONED": "PROVISIONED",

    "FAILED": "FAILED",

    "RELEASING": "RELEASING",

    "SNAPSHOTTING": "SNAPSHOTTING",

    "RESTORING": "RESTORING"
};

export default SlotView;
