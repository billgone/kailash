import ApiClient from '../ApiClient';

class CreateUserRequest {

    constructor(nickName, password, role, username) {

        CreateUserRequest.initialize(this, nickName, password, role, username);
    }

    static initialize(obj, nickName, password, role, username) {
        obj['nickName'] = nickName;
        obj['password'] = password;
        obj['role'] = role;
        obj['username'] = username;
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new CreateUserRequest();

            if (data.hasOwnProperty('agentPool')) {
                obj['agentPool'] = ApiClient.convertToType(data['agentPool'], 'String');
            }
            if (data.hasOwnProperty('nickName')) {
                obj['nickName'] = ApiClient.convertToType(data['nickName'], 'String');
            }
            if (data.hasOwnProperty('password')) {
                obj['password'] = ApiClient.convertToType(data['password'], 'String');
            }
            if (data.hasOwnProperty('role')) {
                obj['role'] = ApiClient.convertToType(data['role'], 'String');
            }
            if (data.hasOwnProperty('tenantId')) {
                obj['tenantId'] = ApiClient.convertToType(data['tenantId'], 'String');
            }
            if (data.hasOwnProperty('username')) {
                obj['username'] = ApiClient.convertToType(data['username'], 'String');
            }
        }
        return obj;
    }

    static validateJSON(data) {

        for (const property of CreateUserRequest.RequiredProperties) {
            if (!data.hasOwnProperty(property)) {
                throw new Error("The required field `" + property + "` is not found in the JSON data: " + JSON.stringify(data));
            }
        }

        if (data['agentPool'] && !(typeof data['agentPool'] === 'string' || data['agentPool'] instanceof String)) {
            throw new Error("Expected the field `agentPool` to be a primitive type in the JSON string but got " + data['agentPool']);
        }

        if (data['nickName'] && !(typeof data['nickName'] === 'string' || data['nickName'] instanceof String)) {
            throw new Error("Expected the field `nickName` to be a primitive type in the JSON string but got " + data['nickName']);
        }

        if (data['password'] && !(typeof data['password'] === 'string' || data['password'] instanceof String)) {
            throw new Error("Expected the field `password` to be a primitive type in the JSON string but got " + data['password']);
        }

        if (data['role'] && !(typeof data['role'] === 'string' || data['role'] instanceof String)) {
            throw new Error("Expected the field `role` to be a primitive type in the JSON string but got " + data['role']);
        }

        if (data['tenantId'] && !(typeof data['tenantId'] === 'string' || data['tenantId'] instanceof String)) {
            throw new Error("Expected the field `tenantId` to be a primitive type in the JSON string but got " + data['tenantId']);
        }

        if (data['username'] && !(typeof data['username'] === 'string' || data['username'] instanceof String)) {
            throw new Error("Expected the field `username` to be a primitive type in the JSON string but got " + data['username']);
        }

        return true;
    }

}

CreateUserRequest.RequiredProperties = ["nickName", "password", "role", "username"];

CreateUserRequest.prototype['agentPool'] = undefined;

CreateUserRequest.prototype['nickName'] = undefined;

CreateUserRequest.prototype['password'] = undefined;

CreateUserRequest.prototype['role'] = undefined;

CreateUserRequest.prototype['tenantId'] = undefined;

CreateUserRequest.prototype['username'] = undefined;

export default CreateUserRequest;
