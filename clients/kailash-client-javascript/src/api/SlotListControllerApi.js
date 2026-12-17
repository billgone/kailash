import ApiClient from "../ApiClient";
import PagedModelSlotView from '../model/PagedModelSlotView';
import PagedModelSnapshot from '../model/PagedModelSnapshot';

export default class SlotListControllerApi {

    constructor(apiClient) {
        this.apiClient = apiClient || ApiClient.instance;
    }

    listSlots(opts, callback) {
      opts = opts || {};
      let postBody = null;

      let pathParams = {
      };
      let queryParams = {
        'category': opts['category'],
        'status': opts['status'],
        'ownerUsername': opts['ownerUsername'],
        'callerApp': opts['callerApp'],
        'callerRun': opts['callerRun'],
        'q': opts['q'],
        'page': opts['page'],
        'size': opts['size'],
        'sort': opts['sort']
      };
      let headerParams = {
      };
      let formParams = {
      };

      let authNames = [];
      let contentTypes = [];
      let accepts = ['*/*'];
      let returnType = PagedModelSlotView;
      return this.apiClient.callApi(
        '/api/slots', 'GET',
        pathParams, queryParams, headerParams, formParams, postBody,
        authNames, contentTypes, accepts, returnType, null, callback
      );
    }

    listSnapshots(opts, callback) {
      opts = opts || {};
      let postBody = null;

      let pathParams = {
      };
      let queryParams = {
        'slotId': opts['slotId'],
        'q': opts['q'],
        'page': opts['page'],
        'size': opts['size'],
        'sort': opts['sort']
      };
      let headerParams = {
      };
      let formParams = {
      };

      let authNames = [];
      let contentTypes = [];
      let accepts = ['*/*'];
      let returnType = PagedModelSnapshot;
      return this.apiClient.callApi(
        '/api/snapshots', 'GET',
        pathParams, queryParams, headerParams, formParams, postBody,
        authNames, contentTypes, accepts, returnType, null, callback
      );
    }

}
