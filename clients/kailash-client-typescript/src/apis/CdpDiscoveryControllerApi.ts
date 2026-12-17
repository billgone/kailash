/* tslint:disable */
/* eslint-disable */

import * as runtime from '../runtime';
import {
    type JsonNode,
    JsonNodeFromJSON,
    JsonNodeToJSON,
} from '../models/JsonNode';

export interface ListRequest {
    slotId: string;
    host: string;
}

export interface VersionRequest {
    slotId: string;
    host: string;
}

export class CdpDiscoveryControllerApi extends runtime.BaseAPI {

    async listRequestOpts(requestParameters: ListRequest): Promise<runtime.RequestOpts> {
        if (requestParameters['slotId'] == null) {
            throw new runtime.RequiredError(
                'slotId',
                'Required parameter "slotId" was null or undefined when calling list().'
            );
        }

        if (requestParameters['host'] == null) {
            throw new runtime.RequiredError(
                'host',
                'Required parameter "host" was null or undefined when calling list().'
            );
        }

        const queryParameters: any = {};

        const headerParameters: runtime.HTTPHeaders = {};

        if (requestParameters['host'] != null) {
            headerParameters['Host'] = String(requestParameters['host']);
        }

        let urlPath = `/api/slots/{slotId}/cdp/json/list`;
        urlPath = urlPath.replace('{slotId}', encodeURIComponent(String(requestParameters['slotId'])));

        return {
            path: urlPath,
            method: 'GET',
            headers: headerParameters,
            query: queryParameters,
        };
    }

    async listRaw(requestParameters: ListRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<runtime.ApiResponse<JsonNode>> {
        const requestOptions = await this.listRequestOpts(requestParameters);
        const response = await this.request(requestOptions, initOverrides);

        return new runtime.JSONApiResponse(response, (jsonValue) => JsonNodeFromJSON(jsonValue));
    }

    async list(requestParameters: ListRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<JsonNode> {
        const response = await this.listRaw(requestParameters, initOverrides);
        return await response.value();
    }

    async versionRequestOpts(requestParameters: VersionRequest): Promise<runtime.RequestOpts> {
        if (requestParameters['slotId'] == null) {
            throw new runtime.RequiredError(
                'slotId',
                'Required parameter "slotId" was null or undefined when calling version().'
            );
        }

        if (requestParameters['host'] == null) {
            throw new runtime.RequiredError(
                'host',
                'Required parameter "host" was null or undefined when calling version().'
            );
        }

        const queryParameters: any = {};

        const headerParameters: runtime.HTTPHeaders = {};

        if (requestParameters['host'] != null) {
            headerParameters['Host'] = String(requestParameters['host']);
        }

        let urlPath = `/api/slots/{slotId}/cdp/json/version`;
        urlPath = urlPath.replace('{slotId}', encodeURIComponent(String(requestParameters['slotId'])));

        return {
            path: urlPath,
            method: 'GET',
            headers: headerParameters,
            query: queryParameters,
        };
    }

    async versionRaw(requestParameters: VersionRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<runtime.ApiResponse<JsonNode>> {
        const requestOptions = await this.versionRequestOpts(requestParameters);
        const response = await this.request(requestOptions, initOverrides);

        return new runtime.JSONApiResponse(response, (jsonValue) => JsonNodeFromJSON(jsonValue));
    }

    async version(requestParameters: VersionRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<JsonNode> {
        const response = await this.versionRaw(requestParameters, initOverrides);
        return await response.value();
    }

}
