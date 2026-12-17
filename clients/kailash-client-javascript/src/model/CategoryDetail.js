import ApiClient from '../ApiClient';
import GaugeFieldDoc from './GaugeFieldDoc';
import SpecFieldDoc from './SpecFieldDoc';

class CategoryDetail {

    constructor() {

        CategoryDetail.initialize(this);
    }

    static initialize(obj) {
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new CategoryDetail();

            if (data.hasOwnProperty('category')) {
                obj['category'] = ApiClient.convertToType(data['category'], 'String');
            }
            if (data.hasOwnProperty('description')) {
                obj['description'] = ApiClient.convertToType(data['description'], 'String');
            }
            if (data.hasOwnProperty('enabled')) {
                obj['enabled'] = ApiClient.convertToType(data['enabled'], 'Boolean');
            }
            if (data.hasOwnProperty('gaugeFields')) {
                obj['gaugeFields'] = ApiClient.convertToType(data['gaugeFields'], [GaugeFieldDoc]);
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
            if (data.hasOwnProperty('seedFields')) {
                obj['seedFields'] = ApiClient.convertToType(data['seedFields'], [SpecFieldDoc]);
            }
            if (data.hasOwnProperty('specFields')) {
                obj['specFields'] = ApiClient.convertToType(data['specFields'], [SpecFieldDoc]);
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
            if (data.hasOwnProperty('usage')) {
                obj['usage'] = ApiClient.convertToType(data['usage'], 'String');
            }
        }
        return obj;
    }

    static validateJSON(data) {

        if (data['category'] && !(typeof data['category'] === 'string' || data['category'] instanceof String)) {
            throw new Error("Expected the field `category` to be a primitive type in the JSON string but got " + data['category']);
        }

        if (data['description'] && !(typeof data['description'] === 'string' || data['description'] instanceof String)) {
            throw new Error("Expected the field `description` to be a primitive type in the JSON string but got " + data['description']);
        }
        if (data['gaugeFields']) {

            if (!Array.isArray(data['gaugeFields'])) {
                throw new Error("Expected the field `gaugeFields` to be an array in the JSON data but got " + data['gaugeFields']);
            }

            for (const item of data['gaugeFields']) {
                GaugeFieldDoc.validateJSON(item);
            };
        }

        if (data['sdkVersion'] && !(typeof data['sdkVersion'] === 'string' || data['sdkVersion'] instanceof String)) {
            throw new Error("Expected the field `sdkVersion` to be a primitive type in the JSON string but got " + data['sdkVersion']);
        }
        if (data['seedFields']) {

            if (!Array.isArray(data['seedFields'])) {
                throw new Error("Expected the field `seedFields` to be an array in the JSON data but got " + data['seedFields']);
            }

            for (const item of data['seedFields']) {
                SpecFieldDoc.validateJSON(item);
            };
        }
        if (data['specFields']) {

            if (!Array.isArray(data['specFields'])) {
                throw new Error("Expected the field `specFields` to be an array in the JSON data but got " + data['specFields']);
            }

            for (const item of data['specFields']) {
                SpecFieldDoc.validateJSON(item);
            };
        }

        if (data['specType'] && !(typeof data['specType'] === 'string' || data['specType'] instanceof String)) {
            throw new Error("Expected the field `specType` to be a primitive type in the JSON string but got " + data['specType']);
        }

        if (!Array.isArray(data['supportedVersions'])) {
            throw new Error("Expected the field `supportedVersions` to be an array in the JSON data but got " + data['supportedVersions']);
        }

        if (data['usage'] && !(typeof data['usage'] === 'string' || data['usage'] instanceof String)) {
            throw new Error("Expected the field `usage` to be a primitive type in the JSON string but got " + data['usage']);
        }

        return true;
    }

}

CategoryDetail.prototype['category'] = undefined;

CategoryDetail.prototype['description'] = undefined;

CategoryDetail.prototype['enabled'] = undefined;

CategoryDetail.prototype['gaugeFields'] = undefined;

CategoryDetail.prototype['healthyCount'] = undefined;

CategoryDetail.prototype['instanceCount'] = undefined;

CategoryDetail.prototype['sdkVersion'] = undefined;

CategoryDetail.prototype['seedFields'] = undefined;

CategoryDetail.prototype['specFields'] = undefined;

CategoryDetail.prototype['specType'] = undefined;

CategoryDetail.prototype['supportedVersions'] = undefined;

CategoryDetail.prototype['totalCapacity'] = undefined;

CategoryDetail.prototype['totalUsed'] = undefined;

CategoryDetail.prototype['usage'] = undefined;

export default CategoryDetail;
