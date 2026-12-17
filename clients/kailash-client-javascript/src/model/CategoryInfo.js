import ApiClient from '../ApiClient';

class CategoryInfo {

    constructor() {

        CategoryInfo.initialize(this);
    }

    static initialize(obj) {
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new CategoryInfo();

            if (data.hasOwnProperty('category')) {
                obj['category'] = ApiClient.convertToType(data['category'], 'String');
            }
            if (data.hasOwnProperty('enabled')) {
                obj['enabled'] = ApiClient.convertToType(data['enabled'], 'Boolean');
            }
            if (data.hasOwnProperty('healthyCount')) {
                obj['healthyCount'] = ApiClient.convertToType(data['healthyCount'], 'Number');
            }
            if (data.hasOwnProperty('instanceCount')) {
                obj['instanceCount'] = ApiClient.convertToType(data['instanceCount'], 'Number');
            }
            if (data.hasOwnProperty('sdkVersion')) {
                obj['sdkVersion'] = ApiClient.convertToType(data['sdkVersion'], 'String');
            }
            if (data.hasOwnProperty('specType')) {
                obj['specType'] = ApiClient.convertToType(data['specType'], 'String');
            }
            if (data.hasOwnProperty('supportedVersions')) {
                obj['supportedVersions'] = ApiClient.convertToType(data['supportedVersions'], ['String']);
            }
            if (data.hasOwnProperty('totalCapacity')) {
                obj['totalCapacity'] = ApiClient.convertToType(data['totalCapacity'], 'Number');
            }
            if (data.hasOwnProperty('totalUsed')) {
                obj['totalUsed'] = ApiClient.convertToType(data['totalUsed'], 'Number');
            }
        }
        return obj;
    }

    static validateJSON(data) {

        if (data['category'] && !(typeof data['category'] === 'string' || data['category'] instanceof String)) {
            throw new Error("Expected the field `category` to be a primitive type in the JSON string but got " + data['category']);
        }

        if (data['sdkVersion'] && !(typeof data['sdkVersion'] === 'string' || data['sdkVersion'] instanceof String)) {
            throw new Error("Expected the field `sdkVersion` to be a primitive type in the JSON string but got " + data['sdkVersion']);
        }

        if (data['specType'] && !(typeof data['specType'] === 'string' || data['specType'] instanceof String)) {
            throw new Error("Expected the field `specType` to be a primitive type in the JSON string but got " + data['specType']);
        }

        if (!Array.isArray(data['supportedVersions'])) {
            throw new Error("Expected the field `supportedVersions` to be an array in the JSON data but got " + data['supportedVersions']);
        }

        return true;
    }

}

CategoryInfo.prototype['category'] = undefined;

CategoryInfo.prototype['enabled'] = undefined;

CategoryInfo.prototype['healthyCount'] = undefined;

CategoryInfo.prototype['instanceCount'] = undefined;

CategoryInfo.prototype['sdkVersion'] = undefined;

CategoryInfo.prototype['specType'] = undefined;

CategoryInfo.prototype['supportedVersions'] = undefined;

CategoryInfo.prototype['totalCapacity'] = undefined;

CategoryInfo.prototype['totalUsed'] = undefined;

export default CategoryInfo;
