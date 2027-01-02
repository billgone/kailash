import ApiClient from '../ApiClient';
import MinioSeedSpec from './MinioSeedSpec';
import PoolSpec from './PoolSpec';
import SlotCredentials from './SlotCredentials';

class MinioSlotSpec {

    constructor(callerApp, callerRun, timeoutSeconds) {

        MinioSlotSpec.initialize(this, callerApp, callerRun, timeoutSeconds);
    }

    static initialize(obj, callerApp, callerRun, timeoutSeconds) {
        obj['callerApp'] = callerApp;
        obj['callerRun'] = callerRun;
        obj['category'] = 'minio';
        obj['timeoutSeconds'] = timeoutSeconds;
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new MinioSlotSpec();

            if (data.hasOwnProperty('bucket')) {
                obj['bucket'] = ApiClient.convertToType(data['bucket'], 'String');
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
            if (data.hasOwnProperty('pool')) {
                obj['pool'] = PoolSpec.constructFromObject(data['pool']);
            }
            if (data.hasOwnProperty('precreateResource')) {
                obj['precreateResource'] = ApiClient.convertToType(data['precreateResource'], 'Boolean');
            }
            if (data.hasOwnProperty('requestedCredentials')) {
                obj['requestedCredentials'] = SlotCredentials.constructFromObject(data['requestedCredentials']);
            }
            if (data.hasOwnProperty('seed')) {
                obj['seed'] = MinioSeedSpec.constructFromObject(data['seed']);
            }
            if (data.hasOwnProperty('timeoutSeconds')) {
                obj['timeoutSeconds'] = ApiClient.convertToType(data['timeoutSeconds'], 'Number');
            }
            if (data.hasOwnProperty('version')) {
                obj['version'] = ApiClient.convertToType(data['version'], 'String');
            }
        }
        return obj;
    }

    static validateJSON(data) {

        for (const property of MinioSlotSpec.RequiredProperties) {
            if (!data.hasOwnProperty(property)) {
                throw new Error("The required field `" + property + "` is not found in the JSON data: " + JSON.stringify(data));
            }
        }

        if (data['bucket'] && !(typeof data['bucket'] === 'string' || data['bucket'] instanceof String)) {
            throw new Error("Expected the field `bucket` to be a primitive type in the JSON string but got " + data['bucket']);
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

        if (data['pool']) {
          PoolSpec.validateJSON(data['pool']);
        }

        if (data['requestedCredentials']) {
          SlotCredentials.validateJSON(data['requestedCredentials']);
        }

        if (data['seed']) {
          MinioSeedSpec.validateJSON(data['seed']);
        }

        if (data['version'] && !(typeof data['version'] === 'string' || data['version'] instanceof String)) {
            throw new Error("Expected the field `version` to be a primitive type in the JSON string but got " + data['version']);
        }

        return true;
    }

}

MinioSlotSpec.RequiredProperties = ["callerApp", "callerRun", "timeoutSeconds"];

MinioSlotSpec.prototype['bucket'] = undefined;

MinioSlotSpec.prototype['callerApp'] = undefined;

MinioSlotSpec.prototype['callerRun'] = undefined;

MinioSlotSpec.prototype['category'] = 'minio';

MinioSlotSpec.prototype['pool'] = undefined;

MinioSlotSpec.prototype['precreateResource'] = undefined;

MinioSlotSpec.prototype['requestedCredentials'] = undefined;

MinioSlotSpec.prototype['seed'] = undefined;

MinioSlotSpec.prototype['timeoutSeconds'] = undefined;

MinioSlotSpec.prototype['version'] = undefined;

export default MinioSlotSpec;
