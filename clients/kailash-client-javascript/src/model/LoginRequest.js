import ApiClient from '../ApiClient';

class LoginRequest {

    constructor(password, username) {

        LoginRequest.initialize(this, password, username);
    }

    static initialize(obj, password, username) {
        obj['password'] = password;
        obj['username'] = username;
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new LoginRequest();

            if (data.hasOwnProperty('password')) {
                obj['password'] = ApiClient.convertToType(data['password'], 'String');
            }
            if (data.hasOwnProperty('username')) {
                obj['username'] = ApiClient.convertToType(data['username'], 'String');
            }
        }
        return obj;
    }

    static validateJSON(data) {

        for (const property of LoginRequest.RequiredProperties) {
            if (!data.hasOwnProperty(property)) {
                throw new Error("The required field `" + property + "` is not found in the JSON data: " + JSON.stringify(data));
            }
        }

        if (data['password'] && !(typeof data['password'] === 'string' || data['password'] instanceof String)) {
            throw new Error("Expected the field `password` to be a primitive type in the JSON string but got " + data['password']);
        }

        if (data['username'] && !(typeof data['username'] === 'string' || data['username'] instanceof String)) {
            throw new Error("Expected the field `username` to be a primitive type in the JSON string but got " + data['username']);
        }

        return true;
    }

}

LoginRequest.RequiredProperties = ["password", "username"];

LoginRequest.prototype['password'] = undefined;

LoginRequest.prototype['username'] = undefined;

export default LoginRequest;
