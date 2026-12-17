/* tslint:disable */
/* eslint-disable */

import * as runtime from '../runtime';
import {
    type CreateTenantRequest,
    CreateTenantRequestFromJSON,
    CreateTenantRequestToJSON,
} from '../models/CreateTenantRequest';
import {
    type TenantResponse,
    TenantResponseFromJSON,
    TenantResponseToJSON,
} from '../models/TenantResponse';
import {
    type UpdateTenantRequest,
    UpdateTenantRequestFromJSON,
    UpdateTenantRequestToJSON,
} from '../models/UpdateTenantRequest';

export interface CreateTenantOperationRequest {
    createTenantRequest: CreateTenantRequest;
}

export interface UpdateTenantOperationRequest {
    tenantId: string;
    updateTenantRequest: UpdateTenantRequest;
}

export class TenantControllerApi extends runtime.BaseAPI {

    async createTenantRequestOpts(requestParameters: CreateTenantOperationRequest): Promise<runtime.RequestOpts> {
        if (requestParameters['createTenantRequest'] == null) {
            throw new runtime.RequiredError(
                'createTenantRequest',
                'Required parameter "createTenantRequest" was null or undefined when calling createTenant().'
            );
        }

        const queryParameters: any = {};

        const headerParameters: runtime.HTTPHeaders = {};

        headerParameters['Content-Type'] = 'application/json';

        let urlPath = `/api/tenants`;

        return {
            path: urlPath,
            method: 'POST',
            headers: headerParameters,
            query: queryParameters,
            body: CreateTenantRequestToJSON(requestParameters['createTenantRequest']),
        };
    }

    async createTenantRaw(requestParameters: CreateTenantOperationRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<runtime.ApiResponse<TenantResponse>> {
        const requestOptions = await this.createTenantRequestOpts(requestParameters);
        const response = await this.request(requestOptions, initOverrides);

        return new runtime.JSONApiResponse(response, (jsonValue) => TenantResponseFromJSON(jsonValue));
    }

    async createTenant(requestParameters: CreateTenantOperationRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<TenantResponse> {
        const response = await this.createTenantRaw(requestParameters, initOverrides);
        return await response.value();
    }

    async listTenantsRequestOpts(): Promise<runtime.RequestOpts> {
        const queryParameters: any = {};

        const headerParameters: runtime.HTTPHeaders = {};

        let urlPath = `/api/tenants`;

        return {
            path: urlPath,
            method: 'GET',
            headers: headerParameters,
            query: queryParameters,
        };
    }

    async listTenantsRaw(initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<runtime.ApiResponse<Array<TenantResponse>>> {
        const requestOptions = await this.listTenantsRequestOpts();
        const response = await this.request(requestOptions, initOverrides);

        return new runtime.JSONApiResponse(response, (jsonValue) => jsonValue.map(TenantResponseFromJSON));
    }

    async listTenants(initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<Array<TenantResponse>> {
        const response = await this.listTenantsRaw(initOverrides);
        return await response.value();
    }

    async updateTenantRequestOpts(requestParameters: UpdateTenantOperationRequest): Promise<runtime.RequestOpts> {
        if (requestParameters['tenantId'] == null) {
            throw new runtime.RequiredError(
                'tenantId',
                'Required parameter "tenantId" was null or undefined when calling updateTenant().'
            );
        }

        if (requestParameters['updateTenantRequest'] == null) {
            throw new runtime.RequiredError(
                'updateTenantRequest',
                'Required parameter "updateTenantRequest" was null or undefined when calling updateTenant().'
            );
        }

        const queryParameters: any = {};

        const headerParameters: runtime.HTTPHeaders = {};

        headerParameters['Content-Type'] = 'application/json';

        let urlPath = `/api/tenants/{tenantId}`;
        urlPath = urlPath.replace('{tenantId}', encodeURIComponent(String(requestParameters['tenantId'])));

        return {
            path: urlPath,
            method: 'PUT',
            headers: headerParameters,
            query: queryParameters,
            body: UpdateTenantRequestToJSON(requestParameters['updateTenantRequest']),
        };
    }

    async updateTenantRaw(requestParameters: UpdateTenantOperationRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<runtime.ApiResponse<TenantResponse>> {
        const requestOptions = await this.updateTenantRequestOpts(requestParameters);
        const response = await this.request(requestOptions, initOverrides);

        return new runtime.JSONApiResponse(response, (jsonValue) => TenantResponseFromJSON(jsonValue));
    }

    async updateTenant(requestParameters: UpdateTenantOperationRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<TenantResponse> {
        const response = await this.updateTenantRaw(requestParameters, initOverrides);
        return await response.value();
    }

}
