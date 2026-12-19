/* tslint:disable */
/* eslint-disable */

import * as runtime from '../runtime';
import {
    type AgentMetricsRefreshResponse,
    AgentMetricsRefreshResponseFromJSON,
    AgentMetricsRefreshResponseToJSON,
} from '../models/AgentMetricsRefreshResponse';

export interface RefreshRequest {
    agentId?: string;
}

export class AgentMetricsControllerApi extends runtime.BaseAPI {

    async refreshRequestOpts(requestParameters: RefreshRequest): Promise<runtime.RequestOpts> {
        const queryParameters: any = {};

        if (requestParameters['agentId'] != null) {
            queryParameters['agentId'] = requestParameters['agentId'];
        }

        const headerParameters: runtime.HTTPHeaders = {};

        let urlPath = `/api/agent-metrics/refresh`;

        return {
            path: urlPath,
            method: 'POST',
            headers: headerParameters,
            query: queryParameters,
        };
    }

    async refreshRaw(requestParameters: RefreshRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<runtime.ApiResponse<AgentMetricsRefreshResponse>> {
        const requestOptions = await this.refreshRequestOpts(requestParameters);
        const response = await this.request(requestOptions, initOverrides);

        return new runtime.JSONApiResponse(response, (jsonValue) => AgentMetricsRefreshResponseFromJSON(jsonValue));
    }

    async refresh(requestParameters: RefreshRequest = {}, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<AgentMetricsRefreshResponse> {
        const response = await this.refreshRaw(requestParameters, initOverrides);
        return await response.value();
    }

}
