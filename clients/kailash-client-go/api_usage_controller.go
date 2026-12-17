package kailashclient

import (
	"bytes"
	"context"
	"io"
	"net/http"
	"net/url"
	"time"
)

type UsageControllerAPIService service

type ApiUsageSummaryRequest struct {
	ctx        context.Context
	ApiService *UsageControllerAPIService
	from       *time.Time
	to         *time.Time
	page       *int32
	size       *int32
	owner      *string
}

func (r ApiUsageSummaryRequest) From(from time.Time) ApiUsageSummaryRequest {
	r.from = &from
	return r
}

func (r ApiUsageSummaryRequest) To(to time.Time) ApiUsageSummaryRequest {
	r.to = &to
	return r
}

func (r ApiUsageSummaryRequest) Page(page int32) ApiUsageSummaryRequest {
	r.page = &page
	return r
}

func (r ApiUsageSummaryRequest) Size(size int32) ApiUsageSummaryRequest {
	r.size = &size
	return r
}

func (r ApiUsageSummaryRequest) Owner(owner string) ApiUsageSummaryRequest {
	r.owner = &owner
	return r
}

func (r ApiUsageSummaryRequest) Execute() (*UsageSummaryPage, *http.Response, error) {
	return r.ApiService.UsageSummaryExecute(r)
}

func (a *UsageControllerAPIService) UsageSummary(ctx context.Context) ApiUsageSummaryRequest {
	return ApiUsageSummaryRequest{
		ApiService: a,
		ctx:        ctx,
	}
}

func (a *UsageControllerAPIService) UsageSummaryExecute(r ApiUsageSummaryRequest) (*UsageSummaryPage, *http.Response, error) {
	var (
		localVarHTTPMethod  = http.MethodGet
		localVarPostBody    interface{}
		formFiles           []formFile
		localVarReturnValue *UsageSummaryPage
	)

	localBasePath, err := a.client.cfg.ServerURLWithContext(r.ctx, "UsageControllerAPIService.UsageSummary")
	if err != nil {
		return localVarReturnValue, nil, &GenericOpenAPIError{error: err.Error()}
	}

	localVarPath := localBasePath + "/api/usage/summary"

	localVarHeaderParams := make(map[string]string)
	localVarQueryParams := url.Values{}
	localVarFormParams := url.Values{}

	if r.from != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "from", r.from, "form", "")
	}
	if r.to != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "to", r.to, "form", "")
	}
	if r.page != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "page", r.page, "form", "")
	} else {
		var defaultValue int32 = 0
		parameterAddToHeaderOrQuery(localVarQueryParams, "page", defaultValue, "form", "")
		r.page = &defaultValue
	}
	if r.size != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "size", r.size, "form", "")
	} else {
		var defaultValue int32 = 20
		parameterAddToHeaderOrQuery(localVarQueryParams, "size", defaultValue, "form", "")
		r.size = &defaultValue
	}
	if r.owner != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "owner", r.owner, "form", "")
	}

	localVarHTTPContentTypes := []string{}

	localVarHTTPContentType := selectHeaderContentType(localVarHTTPContentTypes)
	if localVarHTTPContentType != "" {
		localVarHeaderParams["Content-Type"] = localVarHTTPContentType
	}

	localVarHTTPHeaderAccepts := []string{"*/*"}

	localVarHTTPHeaderAccept := selectHeaderAccept(localVarHTTPHeaderAccepts)
	if localVarHTTPHeaderAccept != "" {
		localVarHeaderParams["Accept"] = localVarHTTPHeaderAccept
	}
	req, err := a.client.prepareRequest(r.ctx, localVarPath, localVarHTTPMethod, localVarPostBody, localVarHeaderParams, localVarQueryParams, localVarFormParams, formFiles)
	if err != nil {
		return localVarReturnValue, nil, err
	}

	localVarHTTPResponse, err := a.client.callAPI(req)
	if err != nil || localVarHTTPResponse == nil {
		return localVarReturnValue, localVarHTTPResponse, err
	}

	localVarBody, err := io.ReadAll(localVarHTTPResponse.Body)
	localVarHTTPResponse.Body.Close()
	localVarHTTPResponse.Body = io.NopCloser(bytes.NewBuffer(localVarBody))
	if err != nil {
		return localVarReturnValue, localVarHTTPResponse, err
	}

	if localVarHTTPResponse.StatusCode >= 300 {
		newErr := &GenericOpenAPIError{
			body:  localVarBody,
			error: localVarHTTPResponse.Status,
		}
		return localVarReturnValue, localVarHTTPResponse, newErr
	}

	err = a.client.decode(&localVarReturnValue, localVarBody, localVarHTTPResponse.Header.Get("Content-Type"))
	if err != nil {
		newErr := &GenericOpenAPIError{
			body:  localVarBody,
			error: err.Error(),
		}
		return localVarReturnValue, localVarHTTPResponse, newErr
	}

	return localVarReturnValue, localVarHTTPResponse, nil
}
