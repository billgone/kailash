import ApiClient from '../ApiClient';
import SlotStatsHourly from './SlotStatsHourly';

class SlotStatsHourlyPage {

    constructor() {

        SlotStatsHourlyPage.initialize(this);
    }

    static initialize(obj) {
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new SlotStatsHourlyPage();

            if (data.hasOwnProperty('items')) {
                obj['items'] = ApiClient.convertToType(data['items'], [SlotStatsHourly]);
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
                SlotStatsHourly.validateJSON(item);
            };
        }

        return true;
    }

}

SlotStatsHourlyPage.prototype['items'] = undefined;

SlotStatsHourlyPage.prototype['page'] = undefined;

SlotStatsHourlyPage.prototype['size'] = undefined;

SlotStatsHourlyPage.prototype['total'] = undefined;

export default SlotStatsHourlyPage;
