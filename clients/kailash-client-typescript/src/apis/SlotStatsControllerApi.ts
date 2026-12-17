/* tslint:disable */
/* eslint-disable */

import * as runtime from '../runtime';
import {
    type SlotStatsHourlyPage,
    SlotStatsHourlyPageFromJSON,
    SlotStatsHourlyPageToJSON,
} from '../models/SlotStatsHourlyPage';
import {
    type SlotStatsSamplePage,
    SlotStatsSamplePageFromJSON,
    SlotStatsSamplePageToJSON,
} from '../models/SlotStatsSamplePage';

export interface ListHourlyRequest {
    category?: Array<string>;
    from?: Date;
    to?: Date;
    page?: number;
    size?: number;
    sort?: string;
    owner?: string;
}

export interface ListSamplesRequest {
    slotId?: string;
    category?: Array<string>;
    from?: Date;
    to?: Date;
    page?: number;
    size?: number;
    sort?: string;
    owner?: string;
}

export class SlotStatsControllerApi extends runtime.BaseAPI {

    async listHourlyRequestOpts(requestParameters: ListHourlyRequest): Promise<runtime.RequestOpts> {
        const queryParameters: any = {};

        if (requestParameters['category'] != null) {
            queryParameters['category'] = requestParameters['category'];
        }

        if (requestParameters['from'] != null) {
            queryParameters['from'] = (requestParameters['from'] as any).toISOString();
        }

        if (requestParameters['to'] != null) {
            queryParameters['to'] = (requestParameters['to'] as any).toISOString();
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

        if (requestParameters['owner'] != null) {
            queryParameters['owner'] = requestParameters['owner'];
        }

        const headerParameters: runtime.HTTPHeaders = {};

        let urlPath = `/api/slot-stats/hourly`;

        return {
            path: urlPath,
            method: 'GET',
            headers: headerParameters,
            query: queryParameters,
        };
    }

    async listHourlyRaw(requestParameters: ListHourlyRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<runtime.ApiResponse<SlotStatsHourlyPage>> {
        const requestOptions = await this.listHourlyRequestOpts(requestParameters);
        const response = await this.request(requestOptions, initOverrides);

        return new runtime.JSONApiResponse(response, (jsonValue) => SlotStatsHourlyPageFromJSON(jsonValue));
    }

    async listHourly(requestParameters: ListHourlyRequest = {}, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<SlotStatsHourlyPage> {
        const response = await this.listHourlyRaw(requestParameters, initOverrides);
        return await response.value();
    }

    async listSamplesRequestOpts(requestParameters: ListSamplesRequest): Promise<runtime.RequestOpts> {
        const queryParameters: any = {};

        if (requestParameters['slotId'] != null) {
            queryParameters['slotId'] = requestParameters['slotId'];
        }

        if (requestParameters['category'] != null) {
            queryParameters['category'] = requestParameters['category'];
        }

        if (requestParameters['from'] != null) {
            queryParameters['from'] = (requestParameters['from'] as any).toISOString();
        }

        if (requestParameters['to'] != null) {
            queryParameters['to'] = (requestParameters['to'] as any).toISOString();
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

        if (requestParameters['owner'] != null) {
            queryParameters['owner'] = requestParameters['owner'];
        }

        const headerParameters: runtime.HTTPHeaders = {};

        let urlPath = `/api/slot-stats/samples`;

        return {
            path: urlPath,
            method: 'GET',
            headers: headerParameters,
            query: queryParameters,
        };
    }

    async listSamplesRaw(requestParameters: ListSamplesRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<runtime.ApiResponse<SlotStatsSamplePage>> {
        const requestOptions = await this.listSamplesRequestOpts(requestParameters);
        const response = await this.request(requestOptions, initOverrides);

        return new runtime.JSONApiResponse(response, (jsonValue) => SlotStatsSamplePageFromJSON(jsonValue));
    }

    async listSamples(requestParameters: ListSamplesRequest = {}, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<SlotStatsSamplePage> {
        const response = await this.listSamplesRaw(requestParameters, initOverrides);
        return await response.value();
    }

}
