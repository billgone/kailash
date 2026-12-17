/* tslint:disable */
/* eslint-disable */

import * as runtime from '../runtime';
import {
    type AcquireRequest,
    AcquireRequestFromJSON,
    AcquireRequestToJSON,
} from '../models/AcquireRequest';
import {
    type ProvisionRequest,
    ProvisionRequestFromJSON,
    ProvisionRequestToJSON,
} from '../models/ProvisionRequest';
import {
    type Slot,
    SlotFromJSON,
    SlotToJSON,
} from '../models/Slot';
import {
    type Snapshot,
    SnapshotFromJSON,
    SnapshotToJSON,
} from '../models/Snapshot';
import {
    type SnapshotCreateRequest,
    SnapshotCreateRequestFromJSON,
    SnapshotCreateRequestToJSON,
} from '../models/SnapshotCreateRequest';

export interface AcquireOperationRequest {
    acquireRequest: AcquireRequest;
}

export interface ProvisionOperationRequest {
    slotId: string;
    provisionRequest: ProvisionRequest;
}

export interface ReleaseRequest {
    slotId: string;
}

export interface SnapshotRequest {
    slotId: string;
    snapshotCreateRequest?: SnapshotCreateRequest;
}

export class SlotControllerApi extends runtime.BaseAPI {

    async acquireRequestOpts(requestParameters: AcquireOperationRequest): Promise<runtime.RequestOpts> {
        if (requestParameters['acquireRequest'] == null) {
            throw new runtime.RequiredError(
                'acquireRequest',
                'Required parameter "acquireRequest" was null or undefined when calling acquire().'
            );
        }

        const queryParameters: any = {};

        const headerParameters: runtime.HTTPHeaders = {};

        headerParameters['Content-Type'] = 'application/json';

        let urlPath = `/api/slots`;

        return {
            path: urlPath,
            method: 'POST',
            headers: headerParameters,
            query: queryParameters,
            body: AcquireRequestToJSON(requestParameters['acquireRequest']),
        };
    }

    async acquireRaw(requestParameters: AcquireOperationRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<runtime.ApiResponse<Slot>> {
        const requestOptions = await this.acquireRequestOpts(requestParameters);
        const response = await this.request(requestOptions, initOverrides);

        return new runtime.JSONApiResponse(response, (jsonValue) => SlotFromJSON(jsonValue));
    }

    async acquire(requestParameters: AcquireOperationRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<Slot> {
        const response = await this.acquireRaw(requestParameters, initOverrides);
        return await response.value();
    }

    async provisionRequestOpts(requestParameters: ProvisionOperationRequest): Promise<runtime.RequestOpts> {
        if (requestParameters['slotId'] == null) {
            throw new runtime.RequiredError(
                'slotId',
                'Required parameter "slotId" was null or undefined when calling provision().'
            );
        }

        if (requestParameters['provisionRequest'] == null) {
            throw new runtime.RequiredError(
                'provisionRequest',
                'Required parameter "provisionRequest" was null or undefined when calling provision().'
            );
        }

        const queryParameters: any = {};

        const headerParameters: runtime.HTTPHeaders = {};

        headerParameters['Content-Type'] = 'application/json';

        let urlPath = `/api/slots/{slotId}/provision`;
        urlPath = urlPath.replace('{slotId}', encodeURIComponent(String(requestParameters['slotId'])));

        return {
            path: urlPath,
            method: 'POST',
            headers: headerParameters,
            query: queryParameters,
            body: ProvisionRequestToJSON(requestParameters['provisionRequest']),
        };
    }

    async provisionRaw(requestParameters: ProvisionOperationRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<runtime.ApiResponse<void>> {
        const requestOptions = await this.provisionRequestOpts(requestParameters);
        const response = await this.request(requestOptions, initOverrides);

        return new runtime.VoidApiResponse(response);
    }

    async provision(requestParameters: ProvisionOperationRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<void> {
        await this.provisionRaw(requestParameters, initOverrides);
    }

    async releaseRequestOpts(requestParameters: ReleaseRequest): Promise<runtime.RequestOpts> {
        if (requestParameters['slotId'] == null) {
            throw new runtime.RequiredError(
                'slotId',
                'Required parameter "slotId" was null or undefined when calling release().'
            );
        }

        const queryParameters: any = {};

        const headerParameters: runtime.HTTPHeaders = {};

        let urlPath = `/api/slots/{slotId}`;
        urlPath = urlPath.replace('{slotId}', encodeURIComponent(String(requestParameters['slotId'])));

        return {
            path: urlPath,
            method: 'DELETE',
            headers: headerParameters,
            query: queryParameters,
        };
    }

    async releaseRaw(requestParameters: ReleaseRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<runtime.ApiResponse<void>> {
        const requestOptions = await this.releaseRequestOpts(requestParameters);
        const response = await this.request(requestOptions, initOverrides);

        return new runtime.VoidApiResponse(response);
    }

    async release(requestParameters: ReleaseRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<void> {
        await this.releaseRaw(requestParameters, initOverrides);
    }

    async snapshotRequestOpts(requestParameters: SnapshotRequest): Promise<runtime.RequestOpts> {
        if (requestParameters['slotId'] == null) {
            throw new runtime.RequiredError(
                'slotId',
                'Required parameter "slotId" was null or undefined when calling snapshot().'
            );
        }

        const queryParameters: any = {};

        const headerParameters: runtime.HTTPHeaders = {};

        headerParameters['Content-Type'] = 'application/json';

        let urlPath = `/api/slots/{slotId}/snapshot`;
        urlPath = urlPath.replace('{slotId}', encodeURIComponent(String(requestParameters['slotId'])));

        return {
            path: urlPath,
            method: 'POST',
            headers: headerParameters,
            query: queryParameters,
            body: SnapshotCreateRequestToJSON(requestParameters['snapshotCreateRequest']),
        };
    }

    async snapshotRaw(requestParameters: SnapshotRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<runtime.ApiResponse<Snapshot>> {
        const requestOptions = await this.snapshotRequestOpts(requestParameters);
        const response = await this.request(requestOptions, initOverrides);

        return new runtime.JSONApiResponse(response, (jsonValue) => SnapshotFromJSON(jsonValue));
    }

    async snapshot(requestParameters: SnapshotRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<Snapshot> {
        const response = await this.snapshotRaw(requestParameters, initOverrides);
        return await response.value();
    }

}
