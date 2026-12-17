import ApiClient from '../ApiClient';

class ChangeOwnPasswordRequest {

    constructor(newPassword, oldPassword) {

        ChangeOwnPasswordRequest.initialize(this, newPassword, oldPassword);
    }

    static initialize(obj, newPassword, oldPassword) {
        obj['newPassword'] = newPassword;
        obj['oldPassword'] = oldPassword;
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new ChangeOwnPasswordRequest();

            if (data.hasOwnProperty('newPassword')) {
                obj['newPassword'] = ApiClient.convertToType(data['newPassword'], 'String');
            }
            if (data.hasOwnProperty('oldPassword')) {
                obj['oldPassword'] = ApiClient.convertToType(data['oldPassword'], 'String');
            }
        }
        return obj;
    }

    static validateJSON(data) {

        for (const property of ChangeOwnPasswordRequest.RequiredProperties) {
            if (!data.hasOwnProperty(property)) {
                throw new Error("The required field `" + property + "` is not found in the JSON data: " + JSON.stringify(data));
            }
        }

        if (data['newPassword'] && !(typeof data['newPassword'] === 'string' || data['newPassword'] instanceof String)) {
            throw new Error("Expected the field `newPassword` to be a primitive type in the JSON string but got " + data['newPassword']);
        }

        if (data['oldPassword'] && !(typeof data['oldPassword'] === 'string' || data['oldPassword'] instanceof String)) {
            throw new Error("Expected the field `oldPassword` to be a primitive type in the JSON string but got " + data['oldPassword']);
        }

        return true;
    }

}

ChangeOwnPasswordRequest.RequiredProperties = ["newPassword", "oldPassword"];

ChangeOwnPasswordRequest.prototype['newPassword'] = undefined;

ChangeOwnPasswordRequest.prototype['oldPassword'] = undefined;

export default ChangeOwnPasswordRequest;
