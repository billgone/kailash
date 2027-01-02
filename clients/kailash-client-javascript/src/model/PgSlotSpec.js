import ApiClient from '../ApiClient';
import PgSeedSpec from './PgSeedSpec';
import PoolSpec from './PoolSpec';
import SlotCredentials from './SlotCredentials';

class PgSlotSpec {

    constructor(callerApp, callerRun, schemaSuffix, timeoutSeconds) {

        PgSlotSpec.initialize(this, callerApp, callerRun, schemaSuffix, timeoutSeconds);
    }

    static initialize(obj, callerApp, callerRun, schemaSuffix, timeoutSeconds) {
        obj['callerApp'] = callerApp;
        obj['callerRun'] = callerRun;
        obj['category'] = 'postgresql';
        obj['schemaSuffix'] = schemaSuffix;
        obj['timeoutSeconds'] = timeoutSeconds;
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new PgSlotSpec();

            if (data.hasOwnProperty('callerApp')) {
                obj['callerApp'] = ApiClient.convertToType(data['callerApp'], 'String');
            }
            if (data.hasOwnProperty('callerRun')) {
                obj['callerRun'] = ApiClient.convertToType(data['callerRun'], 'String');
            }
            if (data.hasOwnProperty('category')) {
                obj['category'] = ApiClient.convertToType(data['category'], 'String');
            }
            if (data.hasOwnProperty('createSchemaPrivilege')) {
                obj['createSchemaPrivilege'] = ApiClient.convertToType(data['createSchemaPrivilege'], 'Boolean');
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
            if (data.hasOwnProperty('schemaSuffix')) {
                obj['schemaSuffix'] = ApiClient.convertToType(data['schemaSuffix'], 'String');
            }
            if (data.hasOwnProperty('seed')) {
                obj['seed'] = PgSeedSpec.constructFromObject(data['seed']);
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

        for (const property of PgSlotSpec.RequiredProperties) {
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

        if (data['pool']) {
          PoolSpec.validateJSON(data['pool']);
        }

        if (data['requestedCredentials']) {
          SlotCredentials.validateJSON(data['requestedCredentials']);
        }

        if (data['schemaSuffix'] && !(typeof data['schemaSuffix'] === 'string' || data['schemaSuffix'] instanceof String)) {
            throw new Error("Expected the field `schemaSuffix` to be a primitive type in the JSON string but got " + data['schemaSuffix']);
        }

        if (data['seed']) {
          PgSeedSpec.validateJSON(data['seed']);
        }

        if (data['version'] && !(typeof data['version'] === 'string' || data['version'] instanceof String)) {
            throw new Error("Expected the field `version` to be a primitive type in the JSON string but got " + data['version']);
        }

        return true;
    }

}

PgSlotSpec.RequiredProperties = ["callerApp", "callerRun", "schemaSuffix", "timeoutSeconds"];

PgSlotSpec.prototype['callerApp'] = undefined;

PgSlotSpec.prototype['callerRun'] = undefined;

PgSlotSpec.prototype['category'] = 'postgresql';

PgSlotSpec.prototype['createSchemaPrivilege'] = undefined;

PgSlotSpec.prototype['pool'] = undefined;

PgSlotSpec.prototype['precreateResource'] = undefined;

PgSlotSpec.prototype['requestedCredentials'] = undefined;

PgSlotSpec.prototype['schemaSuffix'] = undefined;

PgSlotSpec.prototype['seed'] = undefined;

PgSlotSpec.prototype['timeoutSeconds'] = undefined;

PgSlotSpec.prototype['version'] = undefined;

export default PgSlotSpec;
