import ApiClient from '../ApiClient';
import PageMetadata from './PageMetadata';
import SlotView from './SlotView';

class PagedModelSlotView {

    constructor() {

        PagedModelSlotView.initialize(this);
    }

    static initialize(obj) {
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new PagedModelSlotView();

            if (data.hasOwnProperty('content')) {
                obj['content'] = ApiClient.convertToType(data['content'], [SlotView]);
            }
            if (data.hasOwnProperty('page')) {
                obj['page'] = PageMetadata.constructFromObject(data['page']);
            }
        }
        return obj;
    }

    static validateJSON(data) {
        if (data['content']) {

            if (!Array.isArray(data['content'])) {
                throw new Error("Expected the field `content` to be an array in the JSON data but got " + data['content']);
            }

            for (const item of data['content']) {
                SlotView.validateJSON(item);
            };
        }

        if (data['page']) {
          PageMetadata.validateJSON(data['page']);
        }

        return true;
    }

}

PagedModelSlotView.prototype['content'] = undefined;

PagedModelSlotView.prototype['page'] = undefined;

export default PagedModelSlotView;
