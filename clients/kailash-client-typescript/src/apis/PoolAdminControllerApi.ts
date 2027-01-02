/* tslint:disable */
/* eslint-disable */

import * as runtime from '../runtime';
import {
    type PgPoolInstanceView,
    PgPoolInstanceViewFromJSON,
    PgPoolInstanceViewToJSON,
} from '../models/PgPoolInstanceView';

export interface DiscardPgPoolResourceRequest {
    id: string;
}

export class PoolAdminControllerApi extends runtime.BaseAPI {

    async discardPgPoolResourceRequestOpts(requestParameters: DiscardPgPoolResourceRequest): Promise<runtime.RequestOpts> {
        if (requestParameters['id'] == null) {
            throw new runtime.RequiredError(
                'id',
                'Required parameter "id" was null or undefined when calling discardPgPoolResource().'
            );
        }

        const queryParameters: any = {};

        const headerParameters: runtime.HTTPHeaders = {};

        let urlPath = `/api/admin/pg-pool/resources/{id}/discard`;
        urlPath = urlPath.replace('{id}', encodeURIComponent(String(requestParameters['id'])));

        return {
            path: urlPath,
            method: 'POST',
            headers: headerParameters,
            query: queryParameters,
        };
    }

    async discardPgPoolResourceRaw(requestParameters: DiscardPgPoolResourceRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<runtime.ApiResponse<void>> {
        const requestOptions = await this.discardPgPoolResourceRequestOpts(requestParameters);
        const response = await this.request(requestOptions, initOverrides);

        return new runtime.VoidApiResponse(response);
    }

    async discardPgPoolResource(requestParameters: DiscardPgPoolResourceRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<void> {
        await this.discardPgPoolResourceRaw(requestParameters, initOverrides);
    }

    async listPgPoolResourcesRequestOpts(): Promise<runtime.RequestOpts> {
        const queryParameters: any = {};

        const headerParameters: runtime.HTTPHeaders = {};

        let urlPath = `/api/admin/pg-pool/resources`;

        return {
            path: urlPath,
            method: 'GET',
            headers: headerParameters,
            query: queryParameters,
        };
    }

    async listPgPoolResourcesRaw(initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<runtime.ApiResponse<Array<PgPoolInstanceView>>> {
        const requestOptions = await this.listPgPoolResourcesRequestOpts();
        const response = await this.request(requestOptions, initOverrides);

        return new runtime.JSONApiResponse(response, (jsonValue) => jsonValue.map(PgPoolInstanceViewFromJSON));
    }

    async listPgPoolResources(initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<Array<PgPoolInstanceView>> {
        const response = await this.listPgPoolResourcesRaw(initOverrides);
        return await response.value();
    }

}
