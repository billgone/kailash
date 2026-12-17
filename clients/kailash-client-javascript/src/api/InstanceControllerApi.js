import ApiClient from "../ApiClient";
import InstanceDescriptor from '../model/InstanceDescriptor';

export default class InstanceControllerApi {

    constructor(apiClient) {
        this.apiClient = apiClient || ApiClient.instance;
    }

    listInstances(category, callback) {
      let postBody = null;

      if (category === undefined || category === null) {
        throw new Error("Missing the required parameter 'category' when calling listInstances");
      }

      let pathParams = {
        'category': category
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
      let returnType = [InstanceDescriptor];
      return this.apiClient.callApi(
        '/api/categories/{category}/instances', 'GET',
        pathParams, queryParams, headerParams, formParams, postBody,
        authNames, contentTypes, accepts, returnType, null, callback
      );
    }

}
