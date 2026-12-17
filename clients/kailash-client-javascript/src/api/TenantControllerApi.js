import ApiClient from "../ApiClient";
import CreateTenantRequest from '../model/CreateTenantRequest';
import TenantResponse from '../model/TenantResponse';
import UpdateTenantRequest from '../model/UpdateTenantRequest';

export default class TenantControllerApi {

    constructor(apiClient) {
        this.apiClient = apiClient || ApiClient.instance;
    }

    createTenant(createTenantRequest, callback) {
      let postBody = createTenantRequest;

      if (createTenantRequest === undefined || createTenantRequest === null) {
        throw new Error("Missing the required parameter 'createTenantRequest' when calling createTenant");
      }

      let pathParams = {
      };
      let queryParams = {
      };
      let headerParams = {
      };
      let formParams = {
      };

      let authNames = [];
      let contentTypes = ['application/json'];
      let accepts = ['*/*'];
      let returnType = TenantResponse;
      return this.apiClient.callApi(
        '/api/tenants', 'POST',
        pathParams, queryParams, headerParams, formParams, postBody,
        authNames, contentTypes, accepts, returnType, null, callback
      );
    }

    listTenants(callback) {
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
      let returnType = [TenantResponse];
      return this.apiClient.callApi(
        '/api/tenants', 'GET',
        pathParams, queryParams, headerParams, formParams, postBody,
        authNames, contentTypes, accepts, returnType, null, callback
      );
    }

    updateTenant(tenantId, updateTenantRequest, callback) {
      let postBody = updateTenantRequest;

      if (tenantId === undefined || tenantId === null) {
        throw new Error("Missing the required parameter 'tenantId' when calling updateTenant");
      }

      if (updateTenantRequest === undefined || updateTenantRequest === null) {
        throw new Error("Missing the required parameter 'updateTenantRequest' when calling updateTenant");
      }

      let pathParams = {
        'tenantId': tenantId
      };
      let queryParams = {
      };
      let headerParams = {
      };
      let formParams = {
      };

      let authNames = [];
      let contentTypes = ['application/json'];
      let accepts = ['*/*'];
      let returnType = TenantResponse;
      return this.apiClient.callApi(
        '/api/tenants/{tenantId}', 'PUT',
        pathParams, queryParams, headerParams, formParams, postBody,
        authNames, contentTypes, accepts, returnType, null, callback
      );
    }

}
