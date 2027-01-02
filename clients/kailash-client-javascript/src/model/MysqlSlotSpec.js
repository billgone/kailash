import ApiClient from '../ApiClient';
import MysqlSeedSpec from './MysqlSeedSpec';
import PoolSpec from './PoolSpec';
import SlotCredentials from './SlotCredentials';

class MysqlSlotSpec {

    constructor(callerApp, callerRun, timeoutSeconds) {

        MysqlSlotSpec.initialize(this, callerApp, callerRun, timeoutSeconds);
    }

    static initialize(obj, callerApp, callerRun, timeoutSeconds) {
        obj['callerApp'] = callerApp;
        obj['callerRun'] = callerRun;
        obj['category'] = 'mysql';
        obj['timeoutSeconds'] = timeoutSeconds;
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new MysqlSlotSpec();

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
            if (data.hasOwnProperty('databaseName')) {
                obj['databaseName'] = ApiClient.convertToType(data['databaseName'], 'String');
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
                obj['seed'] = MysqlSeedSpec.constructFromObject(data['seed']);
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

        for (const property of MysqlSlotSpec.RequiredProperties) {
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

        if (data['databaseName'] && !(typeof data['databaseName'] === 'string' || data['databaseName'] instanceof String)) {
            throw new Error("Expected the field `databaseName` to be a primitive type in the JSON string but got " + data['databaseName']);
        }

        if (data['pool']) {
          PoolSpec.validateJSON(data['pool']);
        }

        if (data['requestedCredentials']) {
          SlotCredentials.validateJSON(data['requestedCredentials']);
        }

        if (data['seed']) {
          MysqlSeedSpec.validateJSON(data['seed']);
        }

        if (data['version'] && !(typeof data['version'] === 'string' || data['version'] instanceof String)) {
            throw new Error("Expected the field `version` to be a primitive type in the JSON string but got " + data['version']);
        }

        return true;
    }

}

MysqlSlotSpec.RequiredProperties = ["callerApp", "callerRun", "timeoutSeconds"];

MysqlSlotSpec.prototype['callerApp'] = undefined;

MysqlSlotSpec.prototype['callerRun'] = undefined;

MysqlSlotSpec.prototype['category'] = 'mysql';

MysqlSlotSpec.prototype['createSchemaPrivilege'] = undefined;

MysqlSlotSpec.prototype['databaseName'] = undefined;

MysqlSlotSpec.prototype['pool'] = undefined;

MysqlSlotSpec.prototype['precreateResource'] = undefined;

MysqlSlotSpec.prototype['requestedCredentials'] = undefined;

MysqlSlotSpec.prototype['seed'] = undefined;

MysqlSlotSpec.prototype['timeoutSeconds'] = undefined;

MysqlSlotSpec.prototype['version'] = undefined;

export default MysqlSlotSpec;
