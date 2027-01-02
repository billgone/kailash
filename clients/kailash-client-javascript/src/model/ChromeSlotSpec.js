import ApiClient from '../ApiClient';
import PoolSpec from './PoolSpec';
import SlotCredentials from './SlotCredentials';

class ChromeSlotSpec {

    constructor(callerApp, callerRun, timeoutSeconds) {

        ChromeSlotSpec.initialize(this, callerApp, callerRun, timeoutSeconds);
    }

    static initialize(obj, callerApp, callerRun, timeoutSeconds) {
        obj['callerApp'] = callerApp;
        obj['callerRun'] = callerRun;
        obj['category'] = 'chrome';
        obj['timeoutSeconds'] = timeoutSeconds;
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new ChromeSlotSpec();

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
            if (data.hasOwnProperty('proxyPort')) {
                obj['proxyPort'] = ApiClient.convertToType(data['proxyPort'], 'Number');
            }
            if (data.hasOwnProperty('requestedCredentials')) {
                obj['requestedCredentials'] = SlotCredentials.constructFromObject(data['requestedCredentials']);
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

        for (const property of ChromeSlotSpec.RequiredProperties) {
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

        if (data['version'] && !(typeof data['version'] === 'string' || data['version'] instanceof String)) {
            throw new Error("Expected the field `version` to be a primitive type in the JSON string but got " + data['version']);
        }

        return true;
    }

}

ChromeSlotSpec.RequiredProperties = ["callerApp", "callerRun", "timeoutSeconds"];

ChromeSlotSpec.prototype['callerApp'] = undefined;

ChromeSlotSpec.prototype['callerRun'] = undefined;

ChromeSlotSpec.prototype['category'] = 'chrome';

ChromeSlotSpec.prototype['pool'] = undefined;

ChromeSlotSpec.prototype['precreateResource'] = undefined;

ChromeSlotSpec.prototype['proxyPort'] = undefined;

ChromeSlotSpec.prototype['requestedCredentials'] = undefined;

ChromeSlotSpec.prototype['timeoutSeconds'] = undefined;

ChromeSlotSpec.prototype['version'] = undefined;

export default ChromeSlotSpec;
