import ApiClient from '../ApiClient';

class CategoryDataVolume {

    constructor() {

        CategoryDataVolume.initialize(this);
    }

    static initialize(obj) {
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new CategoryDataVolume();

            if (data.hasOwnProperty('category')) {
                obj['category'] = ApiClient.convertToType(data['category'], 'String');
            }
            if (data.hasOwnProperty('docCountLastSum')) {
                obj['docCountLastSum'] = ApiClient.convertToType(data['docCountLastSum'], 'Number');
            }
        }
        return obj;
    }

    static validateJSON(data) {

        if (data['category'] && !(typeof data['category'] === 'string' || data['category'] instanceof String)) {
            throw new Error("Expected the field `category` to be a primitive type in the JSON string but got " + data['category']);
        }

        return true;
    }

}

CategoryDataVolume.prototype['category'] = undefined;

CategoryDataVolume.prototype['docCountLastSum'] = undefined;

export default CategoryDataVolume;
