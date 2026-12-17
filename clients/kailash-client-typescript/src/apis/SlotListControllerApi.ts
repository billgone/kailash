/* tslint:disable */
/* eslint-disable */

import * as runtime from '../runtime';
import {
    type PagedModelSlotView,
    PagedModelSlotViewFromJSON,
    PagedModelSlotViewToJSON,
} from '../models/PagedModelSlotView';
import {
    type PagedModelSnapshot,
    PagedModelSnapshotFromJSON,
    PagedModelSnapshotToJSON,
} from '../models/PagedModelSnapshot';

export interface ListSlotsRequest {
    category?: string;
    status?: string;
    ownerUsername?: string;
    callerApp?: string;
    callerRun?: string;
    q?: string;
    page?: number;
    size?: number;
    sort?: string;
}

export interface ListSnapshotsRequest {
    slotId?: string;
    q?: string;
    page?: number;
    size?: number;
    sort?: string;
}

export class SlotListControllerApi extends runtime.BaseAPI {

    async listSlotsRequestOpts(requestParameters: ListSlotsRequest): Promise<runtime.RequestOpts> {
        const queryParameters: any = {};

        if (requestParameters['category'] != null) {
            queryParameters['category'] = requestParameters['category'];
        }

        if (requestParameters['status'] != null) {
            queryParameters['status'] = requestParameters['status'];
        }

        if (requestParameters['ownerUsername'] != null) {
            queryParameters['ownerUsername'] = requestParameters['ownerUsername'];
        }

        if (requestParameters['callerApp'] != null) {
            queryParameters['callerApp'] = requestParameters['callerApp'];
        }

        if (requestParameters['callerRun'] != null) {
            queryParameters['callerRun'] = requestParameters['callerRun'];
        }

        if (requestParameters['q'] != null) {
            queryParameters['q'] = requestParameters['q'];
        }

        if (requestParameters['page'] != null) {
            queryParameters['page'] = requestParameters['page'];
        }

        if (requestParameters['size'] != null) {
            queryParameters['size'] = requestParameters['size'];
        }

        if (requestParameters['sort'] != null) {
            queryParameters['sort'] = requestParameters['sort'];
        }

        const headerParameters: runtime.HTTPHeaders = {};

        let urlPath = `/api/slots`;

        return {
            path: urlPath,
            method: 'GET',
            headers: headerParameters,
            query: queryParameters,
        };
    }

    async listSlotsRaw(requestParameters: ListSlotsRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<runtime.ApiResponse<PagedModelSlotView>> {
        const requestOptions = await this.listSlotsRequestOpts(requestParameters);
        const response = await this.request(requestOptions, initOverrides);

        return new runtime.JSONApiResponse(response, (jsonValue) => PagedModelSlotViewFromJSON(jsonValue));
    }

    async listSlots(requestParameters: ListSlotsRequest = {}, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<PagedModelSlotView> {
        const response = await this.listSlotsRaw(requestParameters, initOverrides);
        return await response.value();
    }

    async listSnapshotsRequestOpts(requestParameters: ListSnapshotsRequest): Promise<runtime.RequestOpts> {
        const queryParameters: any = {};

        if (requestParameters['slotId'] != null) {
            queryParameters['slotId'] = requestParameters['slotId'];
        }

        if (requestParameters['q'] != null) {
            queryParameters['q'] = requestParameters['q'];
        }

        if (requestParameters['page'] != null) {
            queryParameters['page'] = requestParameters['page'];
        }

        if (requestParameters['size'] != null) {
            queryParameters['size'] = requestParameters['size'];
        }

        if (requestParameters['sort'] != null) {
            queryParameters['sort'] = requestParameters['sort'];
        }

        const headerParameters: runtime.HTTPHeaders = {};

        let urlPath = `/api/snapshots`;

        return {
            path: urlPath,
            method: 'GET',
            headers: headerParameters,
            query: queryParameters,
        };
    }

    async listSnapshotsRaw(requestParameters: ListSnapshotsRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<runtime.ApiResponse<PagedModelSnapshot>> {
        const requestOptions = await this.listSnapshotsRequestOpts(requestParameters);
        const response = await this.request(requestOptions, initOverrides);

        return new runtime.JSONApiResponse(response, (jsonValue) => PagedModelSnapshotFromJSON(jsonValue));
    }

    async listSnapshots(requestParameters: ListSnapshotsRequest = {}, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<PagedModelSnapshot> {
        const response = await this.listSnapshotsRaw(requestParameters, initOverrides);
        return await response.value();
    }

}
