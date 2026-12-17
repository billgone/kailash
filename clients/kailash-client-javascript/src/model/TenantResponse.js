import ApiClient from '../ApiClient';

class TenantResponse {

    constructor() {

        TenantResponse.initialize(this);
    }

    static initialize(obj) {
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new TenantResponse();

            if (data.hasOwnProperty('createdAt')) {
                obj['createdAt'] = ApiClient.convertToType(data['createdAt'], 'Date');
            }
            if (data.hasOwnProperty('providerFallback')) {
                obj['providerFallback'] = ApiClient.convertToType(data['providerFallback'], 'Boolean');
            }
            if (data.hasOwnProperty('providerSlotQuota')) {
                obj['providerSlotQuota'] = ApiClient.convertToType(data['providerSlotQuota'], 'Number');
            }
            if (data.hasOwnProperty('sitePriority')) {
                obj['sitePriority'] = ApiClient.convertToType(data['sitePriority'], ['String']);
            }
            if (data.hasOwnProperty('tenantId')) {
                obj['tenantId'] = ApiClient.convertToType(data['tenantId'], 'String');
            }
            if (data.hasOwnProperty('updatedAt')) {
                obj['updatedAt'] = ApiClient.convertToType(data['updatedAt'], 'Date');
            }
        }
        return obj;
    }

    static validateJSON(data) {

        if (!Array.isArray(data['sitePriority'])) {
            throw new Error("Expected the field `sitePriority` to be an array in the JSON data but got " + data['sitePriority']);
        }

        if (data['tenantId'] && !(typeof data['tenantId'] === 'string' || data['tenantId'] instanceof String)) {
            throw new Error("Expected the field `tenantId` to be a primitive type in the JSON string but got " + data['tenantId']);
        }

        return true;
    }

}

TenantResponse.prototype['createdAt'] = undefined;

TenantResponse.prototype['providerFallback'] = undefined;

TenantResponse.prototype['providerSlotQuota'] = undefined;

TenantResponse.prototype['sitePriority'] = undefined;

TenantResponse.prototype['tenantId'] = undefined;

TenantResponse.prototype['updatedAt'] = undefined;

export default TenantResponse;
