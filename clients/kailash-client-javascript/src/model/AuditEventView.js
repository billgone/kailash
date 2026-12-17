import ApiClient from '../ApiClient';
import JsonNode from './JsonNode';

class AuditEventView {

    constructor() {

        AuditEventView.initialize(this);
    }

    static initialize(obj) {
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new AuditEventView();

            if (data.hasOwnProperty('agentId')) {
                obj['agentId'] = ApiClient.convertToType(data['agentId'], 'String');
            }
            if (data.hasOwnProperty('callerApp')) {
                obj['callerApp'] = ApiClient.convertToType(data['callerApp'], 'String');
            }
            if (data.hasOwnProperty('callerRun')) {
                obj['callerRun'] = ApiClient.convertToType(data['callerRun'], 'String');
            }
            if (data.hasOwnProperty('category')) {
                obj['category'] = ApiClient.convertToType(data['category'], 'String');
            }
            if (data.hasOwnProperty('detail')) {
                obj['detail'] = JsonNode.constructFromObject(data['detail']);
            }
            if (data.hasOwnProperty('durationMs')) {
                obj['durationMs'] = ApiClient.convertToType(data['durationMs'], 'Number');
            }
            if (data.hasOwnProperty('eventType')) {
                obj['eventType'] = ApiClient.convertToType(data['eventType'], 'String');
            }
            if (data.hasOwnProperty('executionPool')) {
                obj['executionPool'] = ApiClient.convertToType(data['executionPool'], 'String');
            }
            if (data.hasOwnProperty('failureReason')) {
                obj['failureReason'] = ApiClient.convertToType(data['failureReason'], 'String');
            }
            if (data.hasOwnProperty('id')) {
                obj['id'] = ApiClient.convertToType(data['id'], 'Number');
            }
            if (data.hasOwnProperty('occurredAt')) {
                obj['occurredAt'] = ApiClient.convertToType(data['occurredAt'], 'Date');
            }
            if (data.hasOwnProperty('operator')) {
                obj['operator'] = ApiClient.convertToType(data['operator'], 'String');
            }
            if (data.hasOwnProperty('outcome')) {
                obj['outcome'] = ApiClient.convertToType(data['outcome'], 'String');
            }
            if (data.hasOwnProperty('ownerUserId')) {
                obj['ownerUserId'] = ApiClient.convertToType(data['ownerUserId'], 'String');
            }
            if (data.hasOwnProperty('resourceName')) {
                obj['resourceName'] = ApiClient.convertToType(data['resourceName'], 'String');
            }
            if (data.hasOwnProperty('slotId')) {
                obj['slotId'] = ApiClient.convertToType(data['slotId'], 'String');
            }
            if (data.hasOwnProperty('slotLifetimeMs')) {
                obj['slotLifetimeMs'] = ApiClient.convertToType(data['slotLifetimeMs'], 'Number');
            }
            if (data.hasOwnProperty('snapshotId')) {
                obj['snapshotId'] = ApiClient.convertToType(data['snapshotId'], 'String');
            }
            if (data.hasOwnProperty('tenantId')) {
                obj['tenantId'] = ApiClient.convertToType(data['tenantId'], 'String');
            }
            if (data.hasOwnProperty('triggerSource')) {
                obj['triggerSource'] = ApiClient.convertToType(data['triggerSource'], 'String');
            }
        }
        return obj;
    }

    static validateJSON(data) {

        if (data['agentId'] && !(typeof data['agentId'] === 'string' || data['agentId'] instanceof String)) {
            throw new Error("Expected the field `agentId` to be a primitive type in the JSON string but got " + data['agentId']);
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

        if (data['detail']) {
          JsonNode.validateJSON(data['detail']);
        }

        if (data['eventType'] && !(typeof data['eventType'] === 'string' || data['eventType'] instanceof String)) {
            throw new Error("Expected the field `eventType` to be a primitive type in the JSON string but got " + data['eventType']);
        }

        if (data['executionPool'] && !(typeof data['executionPool'] === 'string' || data['executionPool'] instanceof String)) {
            throw new Error("Expected the field `executionPool` to be a primitive type in the JSON string but got " + data['executionPool']);
        }

        if (data['failureReason'] && !(typeof data['failureReason'] === 'string' || data['failureReason'] instanceof String)) {
            throw new Error("Expected the field `failureReason` to be a primitive type in the JSON string but got " + data['failureReason']);
        }

        if (data['operator'] && !(typeof data['operator'] === 'string' || data['operator'] instanceof String)) {
            throw new Error("Expected the field `operator` to be a primitive type in the JSON string but got " + data['operator']);
        }

        if (data['outcome'] && !(typeof data['outcome'] === 'string' || data['outcome'] instanceof String)) {
            throw new Error("Expected the field `outcome` to be a primitive type in the JSON string but got " + data['outcome']);
        }

        if (data['ownerUserId'] && !(typeof data['ownerUserId'] === 'string' || data['ownerUserId'] instanceof String)) {
            throw new Error("Expected the field `ownerUserId` to be a primitive type in the JSON string but got " + data['ownerUserId']);
        }

        if (data['resourceName'] && !(typeof data['resourceName'] === 'string' || data['resourceName'] instanceof String)) {
            throw new Error("Expected the field `resourceName` to be a primitive type in the JSON string but got " + data['resourceName']);
        }

        if (data['slotId'] && !(typeof data['slotId'] === 'string' || data['slotId'] instanceof String)) {
            throw new Error("Expected the field `slotId` to be a primitive type in the JSON string but got " + data['slotId']);
        }

        if (data['snapshotId'] && !(typeof data['snapshotId'] === 'string' || data['snapshotId'] instanceof String)) {
            throw new Error("Expected the field `snapshotId` to be a primitive type in the JSON string but got " + data['snapshotId']);
        }

        if (data['tenantId'] && !(typeof data['tenantId'] === 'string' || data['tenantId'] instanceof String)) {
            throw new Error("Expected the field `tenantId` to be a primitive type in the JSON string but got " + data['tenantId']);
        }

        if (data['triggerSource'] && !(typeof data['triggerSource'] === 'string' || data['triggerSource'] instanceof String)) {
            throw new Error("Expected the field `triggerSource` to be a primitive type in the JSON string but got " + data['triggerSource']);
        }

        return true;
    }

}

AuditEventView.prototype['agentId'] = undefined;

AuditEventView.prototype['callerApp'] = undefined;

AuditEventView.prototype['callerRun'] = undefined;

AuditEventView.prototype['category'] = undefined;

AuditEventView.prototype['detail'] = undefined;

AuditEventView.prototype['durationMs'] = undefined;

AuditEventView.prototype['eventType'] = undefined;

AuditEventView.prototype['executionPool'] = undefined;

AuditEventView.prototype['failureReason'] = undefined;

AuditEventView.prototype['id'] = undefined;

AuditEventView.prototype['occurredAt'] = undefined;

AuditEventView.prototype['operator'] = undefined;

AuditEventView.prototype['outcome'] = undefined;

AuditEventView.prototype['ownerUserId'] = undefined;

AuditEventView.prototype['resourceName'] = undefined;

AuditEventView.prototype['slotId'] = undefined;

AuditEventView.prototype['slotLifetimeMs'] = undefined;

AuditEventView.prototype['snapshotId'] = undefined;

AuditEventView.prototype['tenantId'] = undefined;

AuditEventView.prototype['triggerSource'] = undefined;

export default AuditEventView;
