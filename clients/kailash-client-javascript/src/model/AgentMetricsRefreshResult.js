import ApiClient from '../ApiClient';

class AgentMetricsRefreshResult {

    constructor() {

        AgentMetricsRefreshResult.initialize(this);
    }

    static initialize(obj) {
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new AgentMetricsRefreshResult();

            if (data.hasOwnProperty('agentId')) {
                obj['agentId'] = ApiClient.convertToType(data['agentId'], 'String');
            }
            if (data.hasOwnProperty('elapsedMs')) {
                obj['elapsedMs'] = ApiClient.convertToType(data['elapsedMs'], 'Number');
            }
            if (data.hasOwnProperty('familyCount')) {
                obj['familyCount'] = ApiClient.convertToType(data['familyCount'], 'Number');
            }
            if (data.hasOwnProperty('outcome')) {
                obj['outcome'] = ApiClient.convertToType(data['outcome'], 'String');
            }
            if (data.hasOwnProperty('reason')) {
                obj['reason'] = ApiClient.convertToType(data['reason'], 'String');
            }
        }
        return obj;
    }

    static validateJSON(data) {

        if (data['agentId'] && !(typeof data['agentId'] === 'string' || data['agentId'] instanceof String)) {
            throw new Error("Expected the field `agentId` to be a primitive type in the JSON string but got " + data['agentId']);
        }

        if (data['outcome'] && !(typeof data['outcome'] === 'string' || data['outcome'] instanceof String)) {
            throw new Error("Expected the field `outcome` to be a primitive type in the JSON string but got " + data['outcome']);
        }

        if (data['reason'] && !(typeof data['reason'] === 'string' || data['reason'] instanceof String)) {
            throw new Error("Expected the field `reason` to be a primitive type in the JSON string but got " + data['reason']);
        }

        return true;
    }

}

AgentMetricsRefreshResult.prototype['agentId'] = undefined;

AgentMetricsRefreshResult.prototype['elapsedMs'] = undefined;

AgentMetricsRefreshResult.prototype['familyCount'] = undefined;

AgentMetricsRefreshResult.prototype['outcome'] = undefined;

AgentMetricsRefreshResult.prototype['reason'] = undefined;

export default AgentMetricsRefreshResult;
