import ApiClient from '../ApiClient';

class UpdateTenantRequest {

    constructor(providerFallback) {

        UpdateTenantRequest.initialize(this, providerFallback);
    }

    static initialize(obj, providerFallback) {
        obj['providerFallback'] = providerFallback;
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new UpdateTenantRequest();

            if (data.hasOwnProperty('providerFallback')) {
                obj['providerFallback'] = ApiClient.convertToType(data['providerFallback'], 'Boolean');
            }
            if (data.hasOwnProperty('providerSlotQuota')) {
                obj['providerSlotQuota'] = ApiClient.convertToType(data['providerSlotQuota'], 'Number');
            }
            if (data.hasOwnProperty('sitePriority')) {
                obj['sitePriority'] = ApiClient.convertToType(data['sitePriority'], ['String']);
            }
        }
        return obj;
    }

    static validateJSON(data) {

        for (const property of UpdateTenantRequest.RequiredProperties) {
            if (!data.hasOwnProperty(property)) {
                throw new Error("The required field `" + property + "` is not found in the JSON data: " + JSON.stringify(data));
            }
        }

        if (!Array.isArray(data['sitePriority'])) {
            throw new Error("Expected the field `sitePriority` to be an array in the JSON data but got " + data['sitePriority']);
        }

        return true;
    }

}

UpdateTenantRequest.RequiredProperties = ["providerFallback"];

UpdateTenantRequest.prototype['providerFallback'] = undefined;

UpdateTenantRequest.prototype['providerSlotQuota'] = undefined;

UpdateTenantRequest.prototype['sitePriority'] = undefined;

export default UpdateTenantRequest;
