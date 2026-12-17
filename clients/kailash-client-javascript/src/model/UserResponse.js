import ApiClient from '../ApiClient';

class UserResponse {

    constructor() {

        UserResponse.initialize(this);
    }

    static initialize(obj) {
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new UserResponse();

            if (data.hasOwnProperty('agentPool')) {
                obj['agentPool'] = ApiClient.convertToType(data['agentPool'], 'String');
            }
            if (data.hasOwnProperty('createdAt')) {
                obj['createdAt'] = ApiClient.convertToType(data['createdAt'], 'Date');
            }
            if (data.hasOwnProperty('id')) {
                obj['id'] = ApiClient.convertToType(data['id'], 'String');
            }
            if (data.hasOwnProperty('nickName')) {
                obj['nickName'] = ApiClient.convertToType(data['nickName'], 'String');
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

        if (data['agentPool'] && !(typeof data['agentPool'] === 'string' || data['agentPool'] instanceof String)) {
            throw new Error("Expected the field `agentPool` to be a primitive type in the JSON string but got " + data['agentPool']);
        }

        if (data['id'] && !(typeof data['id'] === 'string' || data['id'] instanceof String)) {
            throw new Error("Expected the field `id` to be a primitive type in the JSON string but got " + data['id']);
        }

        if (data['nickName'] && !(typeof data['nickName'] === 'string' || data['nickName'] instanceof String)) {
            throw new Error("Expected the field `nickName` to be a primitive type in the JSON string but got " + data['nickName']);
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

UserResponse.prototype['agentPool'] = undefined;

UserResponse.prototype['createdAt'] = undefined;

UserResponse.prototype['id'] = undefined;

UserResponse.prototype['nickName'] = undefined;

UserResponse.prototype['role'] = undefined;

UserResponse.prototype['tenantId'] = undefined;

UserResponse.prototype['username'] = undefined;

export default UserResponse;
