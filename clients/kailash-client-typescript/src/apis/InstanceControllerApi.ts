/* tslint:disable */
/* eslint-disable */

import * as runtime from '../runtime';
import {
    type InstanceDescriptor,
    InstanceDescriptorFromJSON,
    InstanceDescriptorToJSON,
} from '../models/InstanceDescriptor';

export interface ListInstancesRequest {
    category: string;
}

export class InstanceControllerApi extends runtime.BaseAPI {

    async listInstancesRequestOpts(requestParameters: ListInstancesRequest): Promise<runtime.RequestOpts> {
        if (requestParameters['category'] == null) {
            throw new runtime.RequiredError(
                'category',
                'Required parameter "category" was null or undefined when calling listInstances().'
            );
        }

        const queryParameters: any = {};

        const headerParameters: runtime.HTTPHeaders = {};

        let urlPath = `/api/categories/{category}/instances`;
        urlPath = urlPath.replace('{category}', encodeURIComponent(String(requestParameters['category'])));

        return {
            path: urlPath,
            method: 'GET',
            headers: headerParameters,
            query: queryParameters,
        };
    }

    async listInstancesRaw(requestParameters: ListInstancesRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<runtime.ApiResponse<Array<InstanceDescriptor>>> {
        const requestOptions = await this.listInstancesRequestOpts(requestParameters);
        const response = await this.request(requestOptions, initOverrides);

        return new runtime.JSONApiResponse(response, (jsonValue) => jsonValue.map(InstanceDescriptorFromJSON));
    }

    async listInstances(requestParameters: ListInstancesRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<Array<InstanceDescriptor>> {
        const response = await this.listInstancesRaw(requestParameters, initOverrides);
        return await response.value();
    }

}
