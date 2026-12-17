import ApiClient from "../ApiClient";
import AcquireRequest from '../model/AcquireRequest';
import ProvisionRequest from '../model/ProvisionRequest';
import Slot from '../model/Slot';
import Snapshot from '../model/Snapshot';
import SnapshotCreateRequest from '../model/SnapshotCreateRequest';

export default class SlotControllerApi {

    constructor(apiClient) {
        this.apiClient = apiClient || ApiClient.instance;
    }

    acquire(acquireRequest, callback) {
      let postBody = acquireRequest;

      if (acquireRequest === undefined || acquireRequest === null) {
        throw new Error("Missing the required parameter 'acquireRequest' when calling acquire");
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
      let returnType = Slot;
      return this.apiClient.callApi(
        '/api/slots', 'POST',
        pathParams, queryParams, headerParams, formParams, postBody,
        authNames, contentTypes, accepts, returnType, null, callback
      );
    }

    provision(slotId, provisionRequest, callback) {
      let postBody = provisionRequest;

      if (slotId === undefined || slotId === null) {
        throw new Error("Missing the required parameter 'slotId' when calling provision");
      }

      if (provisionRequest === undefined || provisionRequest === null) {
        throw new Error("Missing the required parameter 'provisionRequest' when calling provision");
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
      let contentTypes = ['application/json'];
      let accepts = [];
      let returnType = null;
      return this.apiClient.callApi(
        '/api/slots/{slotId}/provision', 'POST',
        pathParams, queryParams, headerParams, formParams, postBody,
        authNames, contentTypes, accepts, returnType, null, callback
      );
    }

    release(slotId, callback) {
      let postBody = null;

      if (slotId === undefined || slotId === null) {
        throw new Error("Missing the required parameter 'slotId' when calling release");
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
      let accepts = [];
      let returnType = null;
      return this.apiClient.callApi(
        '/api/slots/{slotId}', 'DELETE',
        pathParams, queryParams, headerParams, formParams, postBody,
        authNames, contentTypes, accepts, returnType, null, callback
      );
    }

    snapshot(slotId, opts, callback) {
      opts = opts || {};
      let postBody = opts['snapshotCreateRequest'];

      if (slotId === undefined || slotId === null) {
        throw new Error("Missing the required parameter 'slotId' when calling snapshot");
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
      let contentTypes = ['application/json'];
      let accepts = ['*/*'];
      let returnType = Snapshot;
      return this.apiClient.callApi(
        '/api/slots/{slotId}/snapshot', 'POST',
        pathParams, queryParams, headerParams, formParams, postBody,
        authNames, contentTypes, accepts, returnType, null, callback
      );
    }

}
