import ApiClient from '../ApiClient';

class Entry {

    constructor() {

        Entry.initialize(this);
    }

    static initialize(obj) {
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new Entry();

            if (data.hasOwnProperty('content')) {
                obj['content'] = ApiClient.convertToType(data['content'], 'Blob');
            }
            if (data.hasOwnProperty('contentType')) {
                obj['contentType'] = ApiClient.convertToType(data['contentType'], 'String');
            }
            if (data.hasOwnProperty('objectKey')) {
                obj['objectKey'] = ApiClient.convertToType(data['objectKey'], 'String');
            }
        }
        return obj;
    }

    static validateJSON(data) {

        if (data['contentType'] && !(typeof data['contentType'] === 'string' || data['contentType'] instanceof String)) {
            throw new Error("Expected the field `contentType` to be a primitive type in the JSON string but got " + data['contentType']);
        }

        if (data['objectKey'] && !(typeof data['objectKey'] === 'string' || data['objectKey'] instanceof String)) {
            throw new Error("Expected the field `objectKey` to be a primitive type in the JSON string but got " + data['objectKey']);
        }

        return true;
    }

}

Entry.prototype['content'] = undefined;

Entry.prototype['contentType'] = undefined;

Entry.prototype['objectKey'] = undefined;

export default Entry;
