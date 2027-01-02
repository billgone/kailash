import ApiClient from '../ApiClient';
import PoolSpec from './PoolSpec';
import RabbitmqSeedSpec from './RabbitmqSeedSpec';
import SlotCredentials from './SlotCredentials';

class RabbitmqSlotSpec {

    constructor(callerApp, callerRun, timeoutSeconds) {

        RabbitmqSlotSpec.initialize(this, callerApp, callerRun, timeoutSeconds);
    }

    static initialize(obj, callerApp, callerRun, timeoutSeconds) {
        obj['callerApp'] = callerApp;
        obj['callerRun'] = callerRun;
        obj['category'] = 'rabbitmq';
        obj['timeoutSeconds'] = timeoutSeconds;
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new RabbitmqSlotSpec();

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
                obj['seed'] = RabbitmqSeedSpec.constructFromObject(data['seed']);
            }
            if (data.hasOwnProperty('timeoutSeconds')) {
                obj['timeoutSeconds'] = ApiClient.convertToType(data['timeoutSeconds'], 'Number');
            }
            if (data.hasOwnProperty('version')) {
                obj['version'] = ApiClient.convertToType(data['version'], 'String');
            }
            if (data.hasOwnProperty('vhostName')) {
                obj['vhostName'] = ApiClient.convertToType(data['vhostName'], 'String');
            }
        }
        return obj;
    }

    static validateJSON(data) {

        for (const property of RabbitmqSlotSpec.RequiredProperties) {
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

        if (data['seed']) {
          RabbitmqSeedSpec.validateJSON(data['seed']);
        }

        if (data['version'] && !(typeof data['version'] === 'string' || data['version'] instanceof String)) {
            throw new Error("Expected the field `version` to be a primitive type in the JSON string but got " + data['version']);
        }

        if (data['vhostName'] && !(typeof data['vhostName'] === 'string' || data['vhostName'] instanceof String)) {
            throw new Error("Expected the field `vhostName` to be a primitive type in the JSON string but got " + data['vhostName']);
        }

        return true;
    }

}

RabbitmqSlotSpec.RequiredProperties = ["callerApp", "callerRun", "timeoutSeconds"];

RabbitmqSlotSpec.prototype['callerApp'] = undefined;

RabbitmqSlotSpec.prototype['callerRun'] = undefined;

RabbitmqSlotSpec.prototype['category'] = 'rabbitmq';

RabbitmqSlotSpec.prototype['pool'] = undefined;

RabbitmqSlotSpec.prototype['precreateResource'] = undefined;

RabbitmqSlotSpec.prototype['requestedCredentials'] = undefined;

RabbitmqSlotSpec.prototype['seed'] = undefined;

RabbitmqSlotSpec.prototype['timeoutSeconds'] = undefined;

RabbitmqSlotSpec.prototype['version'] = undefined;

RabbitmqSlotSpec.prototype['vhostName'] = undefined;

export default RabbitmqSlotSpec;
