import ApiClient from '../ApiClient';

class InstanceDescriptor {

    constructor() {

        InstanceDescriptor.initialize(this);
    }

    static initialize(obj) {
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new InstanceDescriptor();

            if (data.hasOwnProperty('activeSlots')) {
                obj['activeSlots'] = ApiClient.convertToType(data['activeSlots'], 'Number');
            }
            if (data.hasOwnProperty('agentId')) {
                obj['agentId'] = ApiClient.convertToType(data['agentId'], 'String');
            }
            if (data.hasOwnProperty('capacity')) {
                obj['capacity'] = ApiClient.convertToType(data['capacity'], 'Number');
            }
            if (data.hasOwnProperty('category')) {
                obj['category'] = ApiClient.convertToType(data['category'], 'String');
            }
            if (data.hasOwnProperty('endpoint')) {
                obj['endpoint'] = ApiClient.convertToType(data['endpoint'], 'String');
            }
            if (data.hasOwnProperty('gauges')) {
                obj['gauges'] = ApiClient.convertToType(data['gauges'], {'String': 'Number'});
            }
            if (data.hasOwnProperty('healthy')) {
                obj['healthy'] = ApiClient.convertToType(data['healthy'], 'Boolean');
            }
            if (data.hasOwnProperty('lastProbeDetail')) {
                obj['lastProbeDetail'] = ApiClient.convertToType(data['lastProbeDetail'], 'String');
            }
            if (data.hasOwnProperty('lastProbedAt')) {
                obj['lastProbedAt'] = ApiClient.convertToType(data['lastProbedAt'], 'Date');
            }
            if (data.hasOwnProperty('managementUrl')) {
                obj['managementUrl'] = ApiClient.convertToType(data['managementUrl'], 'String');
            }
            if (data.hasOwnProperty('name')) {
                obj['name'] = ApiClient.convertToType(data['name'], 'String');
            }
            if (data.hasOwnProperty('site')) {
                obj['site'] = ApiClient.convertToType(data['site'], 'String');
            }
            if (data.hasOwnProperty('tenantId')) {
                obj['tenantId'] = ApiClient.convertToType(data['tenantId'], 'String');
            }
            if (data.hasOwnProperty('version')) {
                obj['version'] = ApiClient.convertToType(data['version'], 'String');
            }
        }
        return obj;
    }

    static validateJSON(data) {

        if (data['agentId'] && !(typeof data['agentId'] === 'string' || data['agentId'] instanceof String)) {
            throw new Error("Expected the field `agentId` to be a primitive type in the JSON string but got " + data['agentId']);
        }

        if (data['category'] && !(typeof data['category'] === 'string' || data['category'] instanceof String)) {
            throw new Error("Expected the field `category` to be a primitive type in the JSON string but got " + data['category']);
        }

        if (data['endpoint'] && !(typeof data['endpoint'] === 'string' || data['endpoint'] instanceof String)) {
            throw new Error("Expected the field `endpoint` to be a primitive type in the JSON string but got " + data['endpoint']);
        }

        if (data['lastProbeDetail'] && !(typeof data['lastProbeDetail'] === 'string' || data['lastProbeDetail'] instanceof String)) {
            throw new Error("Expected the field `lastProbeDetail` to be a primitive type in the JSON string but got " + data['lastProbeDetail']);
        }

        if (data['managementUrl'] && !(typeof data['managementUrl'] === 'string' || data['managementUrl'] instanceof String)) {
            throw new Error("Expected the field `managementUrl` to be a primitive type in the JSON string but got " + data['managementUrl']);
        }

        if (data['name'] && !(typeof data['name'] === 'string' || data['name'] instanceof String)) {
            throw new Error("Expected the field `name` to be a primitive type in the JSON string but got " + data['name']);
        }

        if (data['site'] && !(typeof data['site'] === 'string' || data['site'] instanceof String)) {
            throw new Error("Expected the field `site` to be a primitive type in the JSON string but got " + data['site']);
        }

        if (data['tenantId'] && !(typeof data['tenantId'] === 'string' || data['tenantId'] instanceof String)) {
            throw new Error("Expected the field `tenantId` to be a primitive type in the JSON string but got " + data['tenantId']);
        }

        if (data['version'] && !(typeof data['version'] === 'string' || data['version'] instanceof String)) {
            throw new Error("Expected the field `version` to be a primitive type in the JSON string but got " + data['version']);
        }

        return true;
    }

}

InstanceDescriptor.prototype['activeSlots'] = undefined;

InstanceDescriptor.prototype['agentId'] = undefined;

InstanceDescriptor.prototype['capacity'] = undefined;

InstanceDescriptor.prototype['category'] = undefined;

InstanceDescriptor.prototype['endpoint'] = undefined;

InstanceDescriptor.prototype['gauges'] = undefined;

InstanceDescriptor.prototype['healthy'] = undefined;

InstanceDescriptor.prototype['lastProbeDetail'] = undefined;

InstanceDescriptor.prototype['lastProbedAt'] = undefined;

InstanceDescriptor.prototype['managementUrl'] = undefined;

InstanceDescriptor.prototype['name'] = undefined;

InstanceDescriptor.prototype['site'] = undefined;

InstanceDescriptor.prototype['tenantId'] = undefined;

InstanceDescriptor.prototype['version'] = undefined;

export default InstanceDescriptor;
