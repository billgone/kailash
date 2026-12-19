import ApiClient from "../ApiClient";
import AgentMetricsRefreshResponse from '../model/AgentMetricsRefreshResponse';

export default class AgentMetricsControllerApi {

    constructor(apiClient) {
        this.apiClient = apiClient || ApiClient.instance;
    }

    refresh(opts, callback) {
      opts = opts || {};
      let postBody = null;

      let pathParams = {
      };
      let queryParams = {
        'agentId': opts['agentId']
      };
      let headerParams = {
      };
      let formParams = {
      };

      let authNames = [];
      let contentTypes = [];
      let accepts = ['*/*'];
      let returnType = AgentMetricsRefreshResponse;
      return this.apiClient.callApi(
        '/api/agent-metrics/refresh', 'POST',
        pathParams, queryParams, headerParams, formParams, postBody,
        authNames, contentTypes, accepts, returnType, null, callback
      );
    }

}
