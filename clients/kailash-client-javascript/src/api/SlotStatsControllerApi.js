import ApiClient from "../ApiClient";
import SlotStatsHourlyPage from '../model/SlotStatsHourlyPage';
import SlotStatsSamplePage from '../model/SlotStatsSamplePage';

export default class SlotStatsControllerApi {

    constructor(apiClient) {
        this.apiClient = apiClient || ApiClient.instance;
    }

    listHourly(opts, callback) {
      opts = opts || {};
      let postBody = null;

      let pathParams = {
      };
      let queryParams = {
        'category': this.apiClient.buildCollectionParam(opts['category'], 'multi'),
        'from': opts['from'],
        'to': opts['to'],
        'page': opts['page'],
        'size': opts['size'],
        'sort': opts['sort'],
        'owner': opts['owner']
      };
      let headerParams = {
      };
      let formParams = {
      };

      let authNames = [];
      let contentTypes = [];
      let accepts = ['*/*'];
      let returnType = SlotStatsHourlyPage;
      return this.apiClient.callApi(
        '/api/slot-stats/hourly', 'GET',
        pathParams, queryParams, headerParams, formParams, postBody,
        authNames, contentTypes, accepts, returnType, null, callback
      );
    }

    listSamples(opts, callback) {
      opts = opts || {};
      let postBody = null;

      let pathParams = {
      };
      let queryParams = {
        'slotId': opts['slotId'],
        'category': this.apiClient.buildCollectionParam(opts['category'], 'multi'),
        'from': opts['from'],
        'to': opts['to'],
        'page': opts['page'],
        'size': opts['size'],
        'sort': opts['sort'],
        'owner': opts['owner']
      };
      let headerParams = {
      };
      let formParams = {
      };

      let authNames = [];
      let contentTypes = [];
      let accepts = ['*/*'];
      let returnType = SlotStatsSamplePage;
      return this.apiClient.callApi(
        '/api/slot-stats/samples', 'GET',
        pathParams, queryParams, headerParams, formParams, postBody,
        authNames, contentTypes, accepts, returnType, null, callback
      );
    }

}
