import ApiClient from "../ApiClient";
import PgPoolInstanceView from '../model/PgPoolInstanceView';

export default class PoolAdminControllerApi {

    constructor(apiClient) {
        this.apiClient = apiClient || ApiClient.instance;
    }

    discardPgPoolResource(id, callback) {
      let postBody = null;

      if (id === undefined || id === null) {
        throw new Error("Missing the required parameter 'id' when calling discardPgPoolResource");
      }

      let pathParams = {
        'id': id
      };
      let queryParams = {
      };
      let headerParams = {
      };
      let formParams = {
      };

      let authNames = [];
      let contentTypes = [];
      let accepts = [];
      let returnType = null;
      return this.apiClient.callApi(
        '/api/admin/pg-pool/resources/{id}/discard', 'POST',
        pathParams, queryParams, headerParams, formParams, postBody,
        authNames, contentTypes, accepts, returnType, null, callback
      );
    }

    listPgPoolResources(callback) {
      let postBody = null;

      let pathParams = {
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
      let returnType = [PgPoolInstanceView];
      return this.apiClient.callApi(
        '/api/admin/pg-pool/resources', 'GET',
        pathParams, queryParams, headerParams, formParams, postBody,
        authNames, contentTypes, accepts, returnType, null, callback
      );
    }

}
