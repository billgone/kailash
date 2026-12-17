/* tslint:disable */
/* eslint-disable */

import * as runtime from '../runtime';
import {
    type CategoryDetail,
    CategoryDetailFromJSON,
    CategoryDetailToJSON,
} from '../models/CategoryDetail';
import {
    type CategoryInfo,
    CategoryInfoFromJSON,
    CategoryInfoToJSON,
} from '../models/CategoryInfo';

export interface DisableRequest {
    category: string;
}

export interface EnableRequest {
    category: string;
}

export interface GetCategoryDetailRequest {
    category: string;
}

export class CategoryControllerApi extends runtime.BaseAPI {

    async disableRequestOpts(requestParameters: DisableRequest): Promise<runtime.RequestOpts> {
        if (requestParameters['category'] == null) {
            throw new runtime.RequiredError(
                'category',
                'Required parameter "category" was null or undefined when calling disable().'
            );
        }

        const queryParameters: any = {};

        const headerParameters: runtime.HTTPHeaders = {};

        let urlPath = `/api/categories/{category}/disable`;
        urlPath = urlPath.replace('{category}', encodeURIComponent(String(requestParameters['category'])));

        return {
            path: urlPath,
            method: 'POST',
            headers: headerParameters,
            query: queryParameters,
        };
    }

    async disableRaw(requestParameters: DisableRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<runtime.ApiResponse<void>> {
        const requestOptions = await this.disableRequestOpts(requestParameters);
        const response = await this.request(requestOptions, initOverrides);

        return new runtime.VoidApiResponse(response);
    }

    async disable(requestParameters: DisableRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<void> {
        await this.disableRaw(requestParameters, initOverrides);
    }

    async enableRequestOpts(requestParameters: EnableRequest): Promise<runtime.RequestOpts> {
        if (requestParameters['category'] == null) {
            throw new runtime.RequiredError(
                'category',
                'Required parameter "category" was null or undefined when calling enable().'
            );
        }

        const queryParameters: any = {};

        const headerParameters: runtime.HTTPHeaders = {};

        let urlPath = `/api/categories/{category}/enable`;
        urlPath = urlPath.replace('{category}', encodeURIComponent(String(requestParameters['category'])));

        return {
            path: urlPath,
            method: 'POST',
            headers: headerParameters,
            query: queryParameters,
        };
    }

    async enableRaw(requestParameters: EnableRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<runtime.ApiResponse<void>> {
        const requestOptions = await this.enableRequestOpts(requestParameters);
        const response = await this.request(requestOptions, initOverrides);

        return new runtime.VoidApiResponse(response);
    }

    async enable(requestParameters: EnableRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<void> {
        await this.enableRaw(requestParameters, initOverrides);
    }

    async getCategoryDetailRequestOpts(requestParameters: GetCategoryDetailRequest): Promise<runtime.RequestOpts> {
        if (requestParameters['category'] == null) {
            throw new runtime.RequiredError(
                'category',
                'Required parameter "category" was null or undefined when calling getCategoryDetail().'
            );
        }

        const queryParameters: any = {};

        const headerParameters: runtime.HTTPHeaders = {};

        let urlPath = `/api/categories/{category}`;
        urlPath = urlPath.replace('{category}', encodeURIComponent(String(requestParameters['category'])));

        return {
            path: urlPath,
            method: 'GET',
            headers: headerParameters,
            query: queryParameters,
        };
    }

    async getCategoryDetailRaw(requestParameters: GetCategoryDetailRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<runtime.ApiResponse<CategoryDetail>> {
        const requestOptions = await this.getCategoryDetailRequestOpts(requestParameters);
        const response = await this.request(requestOptions, initOverrides);

        return new runtime.JSONApiResponse(response, (jsonValue) => CategoryDetailFromJSON(jsonValue));
    }

    async getCategoryDetail(requestParameters: GetCategoryDetailRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<CategoryDetail> {
        const response = await this.getCategoryDetailRaw(requestParameters, initOverrides);
        return await response.value();
    }

    async listCategoriesRequestOpts(): Promise<runtime.RequestOpts> {
        const queryParameters: any = {};

        const headerParameters: runtime.HTTPHeaders = {};

        let urlPath = `/api/categories`;

        return {
            path: urlPath,
            method: 'GET',
            headers: headerParameters,
            query: queryParameters,
        };
    }

    async listCategoriesRaw(initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<runtime.ApiResponse<Array<CategoryInfo>>> {
        const requestOptions = await this.listCategoriesRequestOpts();
        const response = await this.request(requestOptions, initOverrides);

        return new runtime.JSONApiResponse(response, (jsonValue) => jsonValue.map(CategoryInfoFromJSON));
    }

    async listCategories(initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<Array<CategoryInfo>> {
        const response = await this.listCategoriesRaw(initOverrides);
        return await response.value();
    }

}
