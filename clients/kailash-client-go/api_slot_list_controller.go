package kailashclient

import (
	"bytes"
	"context"
	"io"
	"net/http"
	"net/url"
)

type SlotListControllerAPIService service

type ApiListSlotsRequest struct {
	ctx           context.Context
	ApiService    *SlotListControllerAPIService
	category      *string
	status        *string
	ownerUsername *string
	callerApp     *string
	callerRun     *string
	q             *string
	page          *int32
	size          *int32
	sort          *string
}

func (r ApiListSlotsRequest) Category(category string) ApiListSlotsRequest {
	r.category = &category
	return r
}

func (r ApiListSlotsRequest) Status(status string) ApiListSlotsRequest {
	r.status = &status
	return r
}

func (r ApiListSlotsRequest) OwnerUsername(ownerUsername string) ApiListSlotsRequest {
	r.ownerUsername = &ownerUsername
	return r
}

func (r ApiListSlotsRequest) CallerApp(callerApp string) ApiListSlotsRequest {
	r.callerApp = &callerApp
	return r
}

func (r ApiListSlotsRequest) CallerRun(callerRun string) ApiListSlotsRequest {
	r.callerRun = &callerRun
	return r
}

func (r ApiListSlotsRequest) Q(q string) ApiListSlotsRequest {
	r.q = &q
	return r
}

func (r ApiListSlotsRequest) Page(page int32) ApiListSlotsRequest {
	r.page = &page
	return r
}

func (r ApiListSlotsRequest) Size(size int32) ApiListSlotsRequest {
	r.size = &size
	return r
}

func (r ApiListSlotsRequest) Sort(sort string) ApiListSlotsRequest {
	r.sort = &sort
	return r
}

func (r ApiListSlotsRequest) Execute() (*PagedModelSlotView, *http.Response, error) {
	return r.ApiService.ListSlotsExecute(r)
}

func (a *SlotListControllerAPIService) ListSlots(ctx context.Context) ApiListSlotsRequest {
	return ApiListSlotsRequest{
		ApiService: a,
		ctx:        ctx,
	}
}

func (a *SlotListControllerAPIService) ListSlotsExecute(r ApiListSlotsRequest) (*PagedModelSlotView, *http.Response, error) {
	var (
		localVarHTTPMethod  = http.MethodGet
		localVarPostBody    interface{}
		formFiles           []formFile
		localVarReturnValue *PagedModelSlotView
	)

	localBasePath, err := a.client.cfg.ServerURLWithContext(r.ctx, "SlotListControllerAPIService.ListSlots")
	if err != nil {
		return localVarReturnValue, nil, &GenericOpenAPIError{error: err.Error()}
	}

	localVarPath := localBasePath + "/api/slots"

	localVarHeaderParams := make(map[string]string)
	localVarQueryParams := url.Values{}
	localVarFormParams := url.Values{}

	if r.category != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "category", r.category, "form", "")
	}
	if r.status != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "status", r.status, "form", "")
	}
	if r.ownerUsername != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "ownerUsername", r.ownerUsername, "form", "")
	}
	if r.callerApp != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "callerApp", r.callerApp, "form", "")
	}
	if r.callerRun != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "callerRun", r.callerRun, "form", "")
	}
	if r.q != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "q", r.q, "form", "")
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
	if r.sort != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "sort", r.sort, "form", "")
	} else {
		var defaultValue string = "createdAt,desc"
		parameterAddToHeaderOrQuery(localVarQueryParams, "sort", defaultValue, "form", "")
		r.sort = &defaultValue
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

type ApiListSnapshotsRequest struct {
	ctx        context.Context
	ApiService *SlotListControllerAPIService
	slotId     *string
	q          *string
	page       *int32
	size       *int32
	sort       *string
}

func (r ApiListSnapshotsRequest) SlotId(slotId string) ApiListSnapshotsRequest {
	r.slotId = &slotId
	return r
}

func (r ApiListSnapshotsRequest) Q(q string) ApiListSnapshotsRequest {
	r.q = &q
	return r
}

func (r ApiListSnapshotsRequest) Page(page int32) ApiListSnapshotsRequest {
	r.page = &page
	return r
}

func (r ApiListSnapshotsRequest) Size(size int32) ApiListSnapshotsRequest {
	r.size = &size
	return r
}

func (r ApiListSnapshotsRequest) Sort(sort string) ApiListSnapshotsRequest {
	r.sort = &sort
	return r
}

func (r ApiListSnapshotsRequest) Execute() (*PagedModelSnapshot, *http.Response, error) {
	return r.ApiService.ListSnapshotsExecute(r)
}

func (a *SlotListControllerAPIService) ListSnapshots(ctx context.Context) ApiListSnapshotsRequest {
	return ApiListSnapshotsRequest{
		ApiService: a,
		ctx:        ctx,
	}
}

func (a *SlotListControllerAPIService) ListSnapshotsExecute(r ApiListSnapshotsRequest) (*PagedModelSnapshot, *http.Response, error) {
	var (
		localVarHTTPMethod  = http.MethodGet
		localVarPostBody    interface{}
		formFiles           []formFile
		localVarReturnValue *PagedModelSnapshot
	)

	localBasePath, err := a.client.cfg.ServerURLWithContext(r.ctx, "SlotListControllerAPIService.ListSnapshots")
	if err != nil {
		return localVarReturnValue, nil, &GenericOpenAPIError{error: err.Error()}
	}

	localVarPath := localBasePath + "/api/snapshots"

	localVarHeaderParams := make(map[string]string)
	localVarQueryParams := url.Values{}
	localVarFormParams := url.Values{}

	if r.slotId != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "slotId", r.slotId, "form", "")
	}
	if r.q != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "q", r.q, "form", "")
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
	if r.sort != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "sort", r.sort, "form", "")
	} else {
		var defaultValue string = "createdAt,desc"
		parameterAddToHeaderOrQuery(localVarQueryParams, "sort", defaultValue, "form", "")
		r.sort = &defaultValue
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
