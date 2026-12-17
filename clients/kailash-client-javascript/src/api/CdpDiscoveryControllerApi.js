import ApiClient from "../ApiClient";
import JsonNode from '../model/JsonNode';

export default class CdpDiscoveryControllerApi {

    constructor(apiClient) {
        this.apiClient = apiClient || ApiClient.instance;
    }

    list(slotId, host, callback) {
      let postBody = null;

      if (slotId === undefined || slotId === null) {
        throw new Error("Missing the required parameter 'slotId' when calling list");
      }

      if (host === undefined || host === null) {
        throw new Error("Missing the required parameter 'host' when calling list");
      }

      let pathParams = {
        'slotId': slotId
      };
      let queryParams = {
      };
      let headerParams = {
        'Host': host
      };
      let formParams = {
      };

      let authNames = [];
      let contentTypes = [];
      let accepts = ['*/*'];
      let returnType = JsonNode;
      return this.apiClient.callApi(
        '/api/slots/{slotId}/cdp/json/list', 'GET',
        pathParams, queryParams, headerParams, formParams, postBody,
        authNames, contentTypes, accepts, returnType, null, callback
      );
    }

    version(slotId, host, callback) {
      let postBody = null;

      if (slotId === undefined || slotId === null) {
        throw new Error("Missing the required parameter 'slotId' when calling version");
      }

      if (host === undefined || host === null) {
        throw new Error("Missing the required parameter 'host' when calling version");
      }

      let pathParams = {
        'slotId': slotId
      };
      let queryParams = {
      };
      let headerParams = {
        'Host': host
      };
      let formParams = {
      };

      let authNames = [];
      let contentTypes = [];
      let accepts = ['*/*'];
      let returnType = JsonNode;
      return this.apiClient.callApi(
        '/api/slots/{slotId}/cdp/json/version', 'GET',
        pathParams, queryParams, headerParams, formParams, postBody,
        authNames, contentTypes, accepts, returnType, null, callback
      );
    }

}
