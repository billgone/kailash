import ApiClient from '../ApiClient';
import EsSeedSpec from './EsSeedSpec';
import EsTemplateDeclaration from './EsTemplateDeclaration';
import JsonNode from './JsonNode';
import PoolSpec from './PoolSpec';
import SlotCredentials from './SlotCredentials';

class EsSlotSpec {

    constructor(callerApp, callerRun, timeoutSeconds) {

        EsSlotSpec.initialize(this, callerApp, callerRun, timeoutSeconds);
    }

    static initialize(obj, callerApp, callerRun, timeoutSeconds) {
        obj['callerApp'] = callerApp;
        obj['callerRun'] = callerRun;
        obj['category'] = 'elasticsearch';
        obj['timeoutSeconds'] = timeoutSeconds;
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new EsSlotSpec();

            if (data.hasOwnProperty('callerApp')) {
                obj['callerApp'] = ApiClient.convertToType(data['callerApp'], 'String');
            }
            if (data.hasOwnProperty('callerRun')) {
                obj['callerRun'] = ApiClient.convertToType(data['callerRun'], 'String');
            }
            if (data.hasOwnProperty('category')) {
                obj['category'] = ApiClient.convertToType(data['category'], 'String');
            }
            if (data.hasOwnProperty('indexConfig')) {
                obj['indexConfig'] = JsonNode.constructFromObject(data['indexConfig']);
            }
            if (data.hasOwnProperty('indexSuffix')) {
                obj['indexSuffix'] = ApiClient.convertToType(data['indexSuffix'], 'String');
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
                obj['seed'] = EsSeedSpec.constructFromObject(data['seed']);
            }
            if (data.hasOwnProperty('templates')) {
                obj['templates'] = ApiClient.convertToType(data['templates'], [EsTemplateDeclaration]);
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

        for (const property of EsSlotSpec.RequiredProperties) {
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

        if (data['indexConfig']) {
          JsonNode.validateJSON(data['indexConfig']);
        }

        if (data['indexSuffix'] && !(typeof data['indexSuffix'] === 'string' || data['indexSuffix'] instanceof String)) {
            throw new Error("Expected the field `indexSuffix` to be a primitive type in the JSON string but got " + data['indexSuffix']);
        }

        if (data['pool']) {
          PoolSpec.validateJSON(data['pool']);
        }

        if (data['requestedCredentials']) {
          SlotCredentials.validateJSON(data['requestedCredentials']);
        }

        if (data['seed']) {
          EsSeedSpec.validateJSON(data['seed']);
        }
        if (data['templates']) {

            if (!Array.isArray(data['templates'])) {
                throw new Error("Expected the field `templates` to be an array in the JSON data but got " + data['templates']);
            }

            for (const item of data['templates']) {
                EsTemplateDeclaration.validateJSON(item);
            };
        }

        if (data['version'] && !(typeof data['version'] === 'string' || data['version'] instanceof String)) {
            throw new Error("Expected the field `version` to be a primitive type in the JSON string but got " + data['version']);
        }

        return true;
    }

}

EsSlotSpec.RequiredProperties = ["callerApp", "callerRun", "timeoutSeconds"];

EsSlotSpec.prototype['callerApp'] = undefined;

EsSlotSpec.prototype['callerRun'] = undefined;

EsSlotSpec.prototype['category'] = 'elasticsearch';

EsSlotSpec.prototype['indexConfig'] = undefined;

EsSlotSpec.prototype['indexSuffix'] = undefined;

EsSlotSpec.prototype['pool'] = undefined;

EsSlotSpec.prototype['precreateResource'] = undefined;

EsSlotSpec.prototype['requestedCredentials'] = undefined;

EsSlotSpec.prototype['seed'] = undefined;

EsSlotSpec.prototype['templates'] = undefined;

EsSlotSpec.prototype['timeoutSeconds'] = undefined;

EsSlotSpec.prototype['version'] = undefined;

export default EsSlotSpec;
