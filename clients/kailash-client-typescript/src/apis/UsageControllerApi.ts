/* tslint:disable */
/* eslint-disable */

import * as runtime from '../runtime';
import {
    type UsageSummaryPage,
    UsageSummaryPageFromJSON,
    UsageSummaryPageToJSON,
} from '../models/UsageSummaryPage';

export interface UsageSummaryRequest {
    from?: Date;
    to?: Date;
    page?: number;
    size?: number;
    owner?: string;
}

export class UsageControllerApi extends runtime.BaseAPI {

    async usageSummaryRequestOpts(requestParameters: UsageSummaryRequest): Promise<runtime.RequestOpts> {
        const queryParameters: any = {};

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

        if (requestParameters['owner'] != null) {
            queryParameters['owner'] = requestParameters['owner'];
        }

        const headerParameters: runtime.HTTPHeaders = {};

        let urlPath = `/api/usage/summary`;

        return {
            path: urlPath,
            method: 'GET',
            headers: headerParameters,
            query: queryParameters,
        };
    }

    async usageSummaryRaw(requestParameters: UsageSummaryRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<runtime.ApiResponse<UsageSummaryPage>> {
        const requestOptions = await this.usageSummaryRequestOpts(requestParameters);
        const response = await this.request(requestOptions, initOverrides);

        return new runtime.JSONApiResponse(response, (jsonValue) => UsageSummaryPageFromJSON(jsonValue));
    }

    async usageSummary(requestParameters: UsageSummaryRequest = {}, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<UsageSummaryPage> {
        const response = await this.usageSummaryRaw(requestParameters, initOverrides);
        return await response.value();
    }

}
