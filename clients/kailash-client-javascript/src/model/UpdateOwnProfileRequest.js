import ApiClient from '../ApiClient';

class UpdateOwnProfileRequest {

    constructor() {

        UpdateOwnProfileRequest.initialize(this);
    }

    static initialize(obj) {
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new UpdateOwnProfileRequest();

            if (data.hasOwnProperty('nickName')) {
                obj['nickName'] = ApiClient.convertToType(data['nickName'], 'String');
            }
            if (data.hasOwnProperty('username')) {
                obj['username'] = ApiClient.convertToType(data['username'], 'String');
            }
        }
        return obj;
    }

    static validateJSON(data) {

        if (data['nickName'] && !(typeof data['nickName'] === 'string' || data['nickName'] instanceof String)) {
            throw new Error("Expected the field `nickName` to be a primitive type in the JSON string but got " + data['nickName']);
        }

        if (data['username'] && !(typeof data['username'] === 'string' || data['username'] instanceof String)) {
            throw new Error("Expected the field `username` to be a primitive type in the JSON string but got " + data['username']);
        }

        return true;
    }

}

UpdateOwnProfileRequest.prototype['nickName'] = undefined;

UpdateOwnProfileRequest.prototype['username'] = undefined;

export default UpdateOwnProfileRequest;
