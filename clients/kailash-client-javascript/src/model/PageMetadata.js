import ApiClient from '../ApiClient';

class PageMetadata {

    constructor() {

        PageMetadata.initialize(this);
    }

    static initialize(obj) {
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new PageMetadata();

            if (data.hasOwnProperty('number')) {
                obj['number'] = ApiClient.convertToType(data['number'], 'Number');
            }
            if (data.hasOwnProperty('size')) {
                obj['size'] = ApiClient.convertToType(data['size'], 'Number');
            }
            if (data.hasOwnProperty('totalElements')) {
                obj['totalElements'] = ApiClient.convertToType(data['totalElements'], 'Number');
            }
            if (data.hasOwnProperty('totalPages')) {
                obj['totalPages'] = ApiClient.convertToType(data['totalPages'], 'Number');
            }
        }
        return obj;
    }

    static validateJSON(data) {

        return true;
    }

}

PageMetadata.prototype['number'] = undefined;

PageMetadata.prototype['size'] = undefined;

PageMetadata.prototype['totalElements'] = undefined;

PageMetadata.prototype['totalPages'] = undefined;

export default PageMetadata;
