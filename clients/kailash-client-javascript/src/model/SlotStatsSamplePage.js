import ApiClient from '../ApiClient';
import SlotStatsSample from './SlotStatsSample';

class SlotStatsSamplePage {

    constructor() {

        SlotStatsSamplePage.initialize(this);
    }

    static initialize(obj) {
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new SlotStatsSamplePage();

            if (data.hasOwnProperty('items')) {
                obj['items'] = ApiClient.convertToType(data['items'], [SlotStatsSample]);
            }
            if (data.hasOwnProperty('page')) {
                obj['page'] = ApiClient.convertToType(data['page'], 'Number');
            }
            if (data.hasOwnProperty('size')) {
                obj['size'] = ApiClient.convertToType(data['size'], 'Number');
            }
            if (data.hasOwnProperty('total')) {
                obj['total'] = ApiClient.convertToType(data['total'], 'Number');
            }
        }
        return obj;
    }

    static validateJSON(data) {
        if (data['items']) {

            if (!Array.isArray(data['items'])) {
                throw new Error("Expected the field `items` to be an array in the JSON data but got " + data['items']);
            }

            for (const item of data['items']) {
                SlotStatsSample.validateJSON(item);
            };
        }

        return true;
    }

}

SlotStatsSamplePage.prototype['items'] = undefined;

SlotStatsSamplePage.prototype['page'] = undefined;

SlotStatsSamplePage.prototype['size'] = undefined;

SlotStatsSamplePage.prototype['total'] = undefined;

export default SlotStatsSamplePage;
