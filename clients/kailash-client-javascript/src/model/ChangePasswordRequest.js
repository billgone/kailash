import ApiClient from '../ApiClient';

class ChangePasswordRequest {

    constructor(newPassword) {

        ChangePasswordRequest.initialize(this, newPassword);
    }

    static initialize(obj, newPassword) {
        obj['newPassword'] = newPassword;
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new ChangePasswordRequest();

            if (data.hasOwnProperty('newPassword')) {
                obj['newPassword'] = ApiClient.convertToType(data['newPassword'], 'String');
            }
        }
        return obj;
    }

    static validateJSON(data) {

        for (const property of ChangePasswordRequest.RequiredProperties) {
            if (!data.hasOwnProperty(property)) {
                throw new Error("The required field `" + property + "` is not found in the JSON data: " + JSON.stringify(data));
            }
        }

        if (data['newPassword'] && !(typeof data['newPassword'] === 'string' || data['newPassword'] instanceof String)) {
            throw new Error("Expected the field `newPassword` to be a primitive type in the JSON string but got " + data['newPassword']);
        }

        return true;
    }

}

ChangePasswordRequest.RequiredProperties = ["newPassword"];

ChangePasswordRequest.prototype['newPassword'] = undefined;

export default ChangePasswordRequest;
