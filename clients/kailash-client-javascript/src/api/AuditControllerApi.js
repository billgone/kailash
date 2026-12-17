import ApiClient from "../ApiClient";
import AuditEventPage from '../model/AuditEventPage';
import AuditEventView from '../model/AuditEventView';
import AuditStatsResult from '../model/AuditStatsResult';

export default class AuditControllerApi {

    constructor(apiClient) {
        this.apiClient = apiClient || ApiClient.instance;
    }

    auditEvents(opts, callback) {
      opts = opts || {};
      let postBody = null;

      let pathParams = {
      };
      let queryParams = {
        'slotId': opts['slotId'],
        'callerApp': opts['callerApp'],
        'callerRun': opts['callerRun'],
        'category': opts['category'],
        'operator': opts['operator'],
        'eventType': opts['eventType'],
        'outcome': opts['outcome'],
        'triggerSource': opts['triggerSource'],
        'from': opts['from'],
        'to': opts['to'],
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
      let returnType = AuditEventPage;
      return this.apiClient.callApi(
        '/api/audit/events', 'GET',
        pathParams, queryParams, headerParams, formParams, postBody,
        authNames, contentTypes, accepts, returnType, null, callback
      );
    }

    auditEventsExport(opts, callback) {
      opts = opts || {};
      let postBody = null;

      let pathParams = {
      };
      let queryParams = {
        'slotId': opts['slotId'],
        'callerApp': opts['callerApp'],
        'callerRun': opts['callerRun'],
        'category': opts['category'],
        'operator': opts['operator'],
        'eventType': opts['eventType'],
        'outcome': opts['outcome'],
        'triggerSource': opts['triggerSource'],
        'from': opts['from'],
        'to': opts['to']
      };
      let headerParams = {
      };
      let formParams = {
      };

      let authNames = [];
      let contentTypes = [];
      let accepts = ['application/x-ndjson'];
      let returnType = 'Blob';
      return this.apiClient.callApi(
        '/api/audit/events/export', 'GET',
        pathParams, queryParams, headerParams, formParams, postBody,
        authNames, contentTypes, accepts, returnType, null, callback
      );
    }

    auditPurge(opts, callback) {
      opts = opts || {};
      let postBody = null;

      let pathParams = {
      };
      let queryParams = {
        'before': opts['before']
      };
      let headerParams = {
      };
      let formParams = {
      };

      let authNames = [];
      let contentTypes = [];
      let accepts = ['*/*'];
      let returnType = 'Number';
      return this.apiClient.callApi(
        '/api/audit/events', 'DELETE',
        pathParams, queryParams, headerParams, formParams, postBody,
        authNames, contentTypes, accepts, returnType, null, callback
      );
    }

    auditSlotHistory(slotId, callback) {
      let postBody = null;

      if (slotId === undefined || slotId === null) {
        throw new Error("Missing the required parameter 'slotId' when calling auditSlotHistory");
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
      let returnType = [AuditEventView];
      return this.apiClient.callApi(
        '/api/slots/{slotId}/history', 'GET',
        pathParams, queryParams, headerParams, formParams, postBody,
        authNames, contentTypes, accepts, returnType, null, callback
      );
    }

    auditStats(opts, callback) {
      opts = opts || {};
      let postBody = null;

      let pathParams = {
      };
      let queryParams = {
        'groupBy': opts['groupBy'],
        'from': opts['from'],
        'to': opts['to'],
        'granularity': opts['granularity']
      };
      let headerParams = {
      };
      let formParams = {
      };

      let authNames = [];
      let contentTypes = [];
      let accepts = ['*/*'];
      let returnType = AuditStatsResult;
      return this.apiClient.callApi(
        '/api/audit/stats', 'GET',
        pathParams, queryParams, headerParams, formParams, postBody,
        authNames, contentTypes, accepts, returnType, null, callback
      );
    }

}
