import ApiClient from '../ApiClient';
import AgentMetricsRefreshResult from './AgentMetricsRefreshResult';

class AgentMetricsRefreshResponse {

    constructor() {

        AgentMetricsRefreshResponse.initialize(this);
    }

    static initialize(obj) {
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new AgentMetricsRefreshResponse();

            if (data.hasOwnProperty('failed')) {
                obj['failed'] = ApiClient.convertToType(data['failed'], 'Number');
            }
            if (data.hasOwnProperty('results')) {
                obj['results'] = ApiClient.convertToType(data['results'], [AgentMetricsRefreshResult]);
            }
            if (data.hasOwnProperty('skipped')) {
                obj['skipped'] = ApiClient.convertToType(data['skipped'], 'Number');
            }
            if (data.hasOwnProperty('succeeded')) {
                obj['succeeded'] = ApiClient.convertToType(data['succeeded'], 'Number');
            }
        }
        return obj;
    }

    static validateJSON(data) {
        if (data['results']) {

            if (!Array.isArray(data['results'])) {
                throw new Error("Expected the field `results` to be an array in the JSON data but got " + data['results']);
            }

            for (const item of data['results']) {
                AgentMetricsRefreshResult.validateJSON(item);
            };
        }

        return true;
    }

}

AgentMetricsRefreshResponse.prototype['failed'] = undefined;

AgentMetricsRefreshResponse.prototype['results'] = undefined;

AgentMetricsRefreshResponse.prototype['skipped'] = undefined;

AgentMetricsRefreshResponse.prototype['succeeded'] = undefined;

export default AgentMetricsRefreshResponse;
