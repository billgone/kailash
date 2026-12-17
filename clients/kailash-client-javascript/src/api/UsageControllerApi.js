import ApiClient from "../ApiClient";
import UsageSummaryPage from '../model/UsageSummaryPage';

export default class UsageControllerApi {

    constructor(apiClient) {
        this.apiClient = apiClient || ApiClient.instance;
    }

    usageSummary(opts, callback) {
      opts = opts || {};
      let postBody = null;

      let pathParams = {
      };
      let queryParams = {
        'from': opts['from'],
        'to': opts['to'],
        'page': opts['page'],
        'size': opts['size'],
        'owner': opts['owner']
      };
      let headerParams = {
      };
      let formParams = {
      };

      let authNames = [];
      let contentTypes = [];
      let accepts = ['*/*'];
      let returnType = UsageSummaryPage;
      return this.apiClient.callApi(
        '/api/usage/summary', 'GET',
        pathParams, queryParams, headerParams, formParams, postBody,
        authNames, contentTypes, accepts, returnType, null, callback
      );
    }

}
