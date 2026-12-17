import ApiClient from '../ApiClient';

class CreateTenantRequest {

    constructor(providerFallback, tenantId) {

        CreateTenantRequest.initialize(this, providerFallback, tenantId);
    }

    static initialize(obj, providerFallback, tenantId) {
        obj['providerFallback'] = providerFallback;
        obj['tenantId'] = tenantId;
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new CreateTenantRequest();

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
        }
        return obj;
    }

    static validateJSON(data) {

        for (const property of CreateTenantRequest.RequiredProperties) {
            if (!data.hasOwnProperty(property)) {
                throw new Error("The required field `" + property + "` is not found in the JSON data: " + JSON.stringify(data));
            }
        }

        if (!Array.isArray(data['sitePriority'])) {
            throw new Error("Expected the field `sitePriority` to be an array in the JSON data but got " + data['sitePriority']);
        }

        if (data['tenantId'] && !(typeof data['tenantId'] === 'string' || data['tenantId'] instanceof String)) {
            throw new Error("Expected the field `tenantId` to be a primitive type in the JSON string but got " + data['tenantId']);
        }

        return true;
    }

}

CreateTenantRequest.RequiredProperties = ["providerFallback", "tenantId"];

CreateTenantRequest.prototype['providerFallback'] = undefined;

CreateTenantRequest.prototype['providerSlotQuota'] = undefined;

CreateTenantRequest.prototype['sitePriority'] = undefined;

CreateTenantRequest.prototype['tenantId'] = undefined;

export default CreateTenantRequest;
