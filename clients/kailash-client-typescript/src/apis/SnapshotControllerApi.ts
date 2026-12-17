/* tslint:disable */
/* eslint-disable */

import * as runtime from '../runtime';

export interface DeleteSnapshotRequest {
    snapshotId: string;
}

export interface RestoreRequest {
    snapshotId: string;
}

export class SnapshotControllerApi extends runtime.BaseAPI {

    async deleteSnapshotRequestOpts(requestParameters: DeleteSnapshotRequest): Promise<runtime.RequestOpts> {
        if (requestParameters['snapshotId'] == null) {
            throw new runtime.RequiredError(
                'snapshotId',
                'Required parameter "snapshotId" was null or undefined when calling deleteSnapshot().'
            );
        }

        const queryParameters: any = {};

        const headerParameters: runtime.HTTPHeaders = {};

        let urlPath = `/api/snapshots/{snapshotId}`;
        urlPath = urlPath.replace('{snapshotId}', encodeURIComponent(String(requestParameters['snapshotId'])));

        return {
            path: urlPath,
            method: 'DELETE',
            headers: headerParameters,
            query: queryParameters,
        };
    }

    async deleteSnapshotRaw(requestParameters: DeleteSnapshotRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<runtime.ApiResponse<void>> {
        const requestOptions = await this.deleteSnapshotRequestOpts(requestParameters);
        const response = await this.request(requestOptions, initOverrides);

        return new runtime.VoidApiResponse(response);
    }

    async deleteSnapshot(requestParameters: DeleteSnapshotRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<void> {
        await this.deleteSnapshotRaw(requestParameters, initOverrides);
    }

    async restoreRequestOpts(requestParameters: RestoreRequest): Promise<runtime.RequestOpts> {
        if (requestParameters['snapshotId'] == null) {
            throw new runtime.RequiredError(
                'snapshotId',
                'Required parameter "snapshotId" was null or undefined when calling restore().'
            );
        }

        const queryParameters: any = {};

        const headerParameters: runtime.HTTPHeaders = {};

        let urlPath = `/api/snapshots/{snapshotId}/restore`;
        urlPath = urlPath.replace('{snapshotId}', encodeURIComponent(String(requestParameters['snapshotId'])));

        return {
            path: urlPath,
            method: 'POST',
            headers: headerParameters,
            query: queryParameters,
        };
    }

    async restoreRaw(requestParameters: RestoreRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<runtime.ApiResponse<void>> {
        const requestOptions = await this.restoreRequestOpts(requestParameters);
        const response = await this.request(requestOptions, initOverrides);

        return new runtime.VoidApiResponse(response);
    }

    async restore(requestParameters: RestoreRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<void> {
        await this.restoreRaw(requestParameters, initOverrides);
    }

}
