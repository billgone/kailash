import ApiClient from "../ApiClient";
import HealthProbe from '../model/HealthProbe';
import LogsProbe from '../model/LogsProbe';
import StatsProbe from '../model/StatsProbe';

export default class ProbeControllerApi {

    constructor(apiClient) {
        this.apiClient = apiClient || ApiClient.instance;
    }

    health(slotId, callback) {
      let postBody = null;

      if (slotId === undefined || slotId === null) {
        throw new Error("Missing the required parameter 'slotId' when calling health");
      }

      let pathParams = {
        'slotId': slotId
      };
      let queryParams = {
      };
      let headerParams = {
      };
      let formParams = {
      };

      let authNames = [];
      let contentTypes = [];
      let accepts = ['*/*'];
      let returnType = HealthProbe;
      return this.apiClient.callApi(
        '/api/slots/{slotId}/health', 'GET',
        pathParams, queryParams, headerParams, formParams, postBody,
        authNames, contentTypes, accepts, returnType, null, callback
      );
    }

    logs(slotId, opts, callback) {
      opts = opts || {};
      let postBody = null;

      if (slotId === undefined || slotId === null) {
        throw new Error("Missing the required parameter 'slotId' when calling logs");
      }

      let pathParams = {
        'slotId': slotId
      };
      let queryParams = {
        'page': opts['page'],
        'size': opts['size'],
        'query': opts['query']
      };
      let headerParams = {
      };
      let formParams = {
      };

      let authNames = [];
      let contentTypes = [];
      let accepts = ['*/*'];
      let returnType = LogsProbe;
      return this.apiClient.callApi(
        '/api/slots/{slotId}/logs', 'GET',
        pathParams, queryParams, headerParams, formParams, postBody,
        authNames, contentTypes, accepts, returnType, null, callback
      );
    }

    stats(slotId, callback) {
      let postBody = null;

      if (slotId === undefined || slotId === null) {
        throw new Error("Missing the required parameter 'slotId' when calling stats");
      }

      let pathParams = {
        'slotId': slotId
      };
      let queryParams = {
      };
      let headerParams = {
      };
      let formParams = {
      };

      let authNames = [];
      let contentTypes = [];
      let accepts = ['*/*'];
      let returnType = StatsProbe;
      return this.apiClient.callApi(
        '/api/slots/{slotId}/stats', 'GET',
        pathParams, queryParams, headerParams, formParams, postBody,
        authNames, contentTypes, accepts, returnType, null, callback
      );
    }

}
