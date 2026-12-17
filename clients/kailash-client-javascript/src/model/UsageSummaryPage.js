import ApiClient from '../ApiClient';
import UsageSummaryView from './UsageSummaryView';

class UsageSummaryPage {

    constructor() {

        UsageSummaryPage.initialize(this);
    }

    static initialize(obj) {
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new UsageSummaryPage();

            if (data.hasOwnProperty('items')) {
                obj['items'] = ApiClient.convertToType(data['items'], [UsageSummaryView]);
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
                UsageSummaryView.validateJSON(item);
            };
        }

        return true;
    }

}

UsageSummaryPage.prototype['items'] = undefined;

UsageSummaryPage.prototype['page'] = undefined;

UsageSummaryPage.prototype['size'] = undefined;

UsageSummaryPage.prototype['total'] = undefined;

export default UsageSummaryPage;
