/* tslint:disable */
/* eslint-disable */

import * as runtime from '../runtime';
import {
    type HealthProbe,
    HealthProbeFromJSON,
    HealthProbeToJSON,
} from '../models/HealthProbe';
import {
    type LogsProbe,
    LogsProbeFromJSON,
    LogsProbeToJSON,
} from '../models/LogsProbe';
import {
    type StatsProbe,
    StatsProbeFromJSON,
    StatsProbeToJSON,
} from '../models/StatsProbe';

export interface HealthRequest {
    slotId: string;
}

export interface LogsRequest {
    slotId: string;
    page?: number;
    size?: number;
    query?: string;
}

export interface StatsRequest {
    slotId: string;
}

export class ProbeControllerApi extends runtime.BaseAPI {

    async healthRequestOpts(requestParameters: HealthRequest): Promise<runtime.RequestOpts> {
        if (requestParameters['slotId'] == null) {
            throw new runtime.RequiredError(
                'slotId',
                'Required parameter "slotId" was null or undefined when calling health().'
            );
        }

        const queryParameters: any = {};

        const headerParameters: runtime.HTTPHeaders = {};

        let urlPath = `/api/slots/{slotId}/health`;
        urlPath = urlPath.replace('{slotId}', encodeURIComponent(String(requestParameters['slotId'])));

        return {
            path: urlPath,
            method: 'GET',
            headers: headerParameters,
            query: queryParameters,
        };
    }

    async healthRaw(requestParameters: HealthRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<runtime.ApiResponse<HealthProbe>> {
        const requestOptions = await this.healthRequestOpts(requestParameters);
        const response = await this.request(requestOptions, initOverrides);

        return new runtime.JSONApiResponse(response, (jsonValue) => HealthProbeFromJSON(jsonValue));
    }

    async health(requestParameters: HealthRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<HealthProbe> {
        const response = await this.healthRaw(requestParameters, initOverrides);
        return await response.value();
    }

    async logsRequestOpts(requestParameters: LogsRequest): Promise<runtime.RequestOpts> {
        if (requestParameters['slotId'] == null) {
            throw new runtime.RequiredError(
                'slotId',
                'Required parameter "slotId" was null or undefined when calling logs().'
            );
        }

        const queryParameters: any = {};

        if (requestParameters['page'] != null) {
            queryParameters['page'] = requestParameters['page'];
        }

        if (requestParameters['size'] != null) {
            queryParameters['size'] = requestParameters['size'];
        }

        if (requestParameters['query'] != null) {
            queryParameters['query'] = requestParameters['query'];
        }

        const headerParameters: runtime.HTTPHeaders = {};

        let urlPath = `/api/slots/{slotId}/logs`;
        urlPath = urlPath.replace('{slotId}', encodeURIComponent(String(requestParameters['slotId'])));

        return {
            path: urlPath,
            method: 'GET',
            headers: headerParameters,
            query: queryParameters,
        };
    }

    async logsRaw(requestParameters: LogsRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<runtime.ApiResponse<LogsProbe>> {
        const requestOptions = await this.logsRequestOpts(requestParameters);
        const response = await this.request(requestOptions, initOverrides);

        return new runtime.JSONApiResponse(response, (jsonValue) => LogsProbeFromJSON(jsonValue));
    }

    async logs(requestParameters: LogsRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<LogsProbe> {
        const response = await this.logsRaw(requestParameters, initOverrides);
        return await response.value();
    }

    async statsRequestOpts(requestParameters: StatsRequest): Promise<runtime.RequestOpts> {
        if (requestParameters['slotId'] == null) {
            throw new runtime.RequiredError(
                'slotId',
                'Required parameter "slotId" was null or undefined when calling stats().'
            );
        }

        const queryParameters: any = {};

        const headerParameters: runtime.HTTPHeaders = {};

        let urlPath = `/api/slots/{slotId}/stats`;
        urlPath = urlPath.replace('{slotId}', encodeURIComponent(String(requestParameters['slotId'])));

        return {
            path: urlPath,
            method: 'GET',
            headers: headerParameters,
            query: queryParameters,
        };
    }

    async statsRaw(requestParameters: StatsRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<runtime.ApiResponse<StatsProbe>> {
        const requestOptions = await this.statsRequestOpts(requestParameters);
        const response = await this.request(requestOptions, initOverrides);

        return new runtime.JSONApiResponse(response, (jsonValue) => StatsProbeFromJSON(jsonValue));
    }

    async stats(requestParameters: StatsRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<StatsProbe> {
        const response = await this.statsRaw(requestParameters, initOverrides);
        return await response.value();
    }

}
