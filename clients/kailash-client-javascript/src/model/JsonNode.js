import ApiClient from '../ApiClient';

class JsonNode {

    constructor() {

        JsonNode.initialize(this);
    }

    static initialize(obj) {
    }

    static constructFromObject(data, obj) {
        if (data) {
            obj = obj || new JsonNode();

            if (data.hasOwnProperty('array')) {
                obj['array'] = ApiClient.convertToType(data['array'], 'Boolean');
            }
            if (data.hasOwnProperty('bigDecimal')) {
                obj['bigDecimal'] = ApiClient.convertToType(data['bigDecimal'], 'Boolean');
            }
            if (data.hasOwnProperty('bigInteger')) {
                obj['bigInteger'] = ApiClient.convertToType(data['bigInteger'], 'Boolean');
            }
            if (data.hasOwnProperty('binary')) {
                obj['binary'] = ApiClient.convertToType(data['binary'], 'Boolean');
            }
            if (data.hasOwnProperty('boolean')) {
                obj['boolean'] = ApiClient.convertToType(data['boolean'], 'Boolean');
            }
            if (data.hasOwnProperty('container')) {
                obj['container'] = ApiClient.convertToType(data['container'], 'Boolean');
            }
            if (data.hasOwnProperty('double')) {
                obj['double'] = ApiClient.convertToType(data['double'], 'Boolean');
            }
            if (data.hasOwnProperty('embeddedValue')) {
                obj['embeddedValue'] = ApiClient.convertToType(data['embeddedValue'], 'Boolean');
            }
            if (data.hasOwnProperty('empty')) {
                obj['empty'] = ApiClient.convertToType(data['empty'], 'Boolean');
            }
            if (data.hasOwnProperty('float')) {
                obj['float'] = ApiClient.convertToType(data['float'], 'Boolean');
            }
            if (data.hasOwnProperty('floatingPointNumber')) {
                obj['floatingPointNumber'] = ApiClient.convertToType(data['floatingPointNumber'], 'Boolean');
            }
            if (data.hasOwnProperty('int')) {
                obj['int'] = ApiClient.convertToType(data['int'], 'Boolean');
            }
            if (data.hasOwnProperty('integralNumber')) {
                obj['integralNumber'] = ApiClient.convertToType(data['integralNumber'], 'Boolean');
            }
            if (data.hasOwnProperty('long')) {
                obj['long'] = ApiClient.convertToType(data['long'], 'Boolean');
            }
            if (data.hasOwnProperty('missingNode')) {
                obj['missingNode'] = ApiClient.convertToType(data['missingNode'], 'Boolean');
            }
            if (data.hasOwnProperty('nodeType')) {
                obj['nodeType'] = ApiClient.convertToType(data['nodeType'], 'String');
            }
            if (data.hasOwnProperty('null')) {
                obj['null'] = ApiClient.convertToType(data['null'], 'Boolean');
            }
            if (data.hasOwnProperty('number')) {
                obj['number'] = ApiClient.convertToType(data['number'], 'Boolean');
            }
            if (data.hasOwnProperty('object')) {
                obj['object'] = ApiClient.convertToType(data['object'], 'Boolean');
            }
            if (data.hasOwnProperty('pojo')) {
                obj['pojo'] = ApiClient.convertToType(data['pojo'], 'Boolean');
            }
            if (data.hasOwnProperty('short')) {
                obj['short'] = ApiClient.convertToType(data['short'], 'Boolean');
            }
            if (data.hasOwnProperty('string')) {
                obj['string'] = ApiClient.convertToType(data['string'], 'Boolean');
            }
            if (data.hasOwnProperty('textual')) {
                obj['textual'] = ApiClient.convertToType(data['textual'], 'Boolean');
            }
            if (data.hasOwnProperty('valueNode')) {
                obj['valueNode'] = ApiClient.convertToType(data['valueNode'], 'Boolean');
            }
        }
        return obj;
    }

    static validateJSON(data) {

        if (data['nodeType'] && !(typeof data['nodeType'] === 'string' || data['nodeType'] instanceof String)) {
            throw new Error("Expected the field `nodeType` to be a primitive type in the JSON string but got " + data['nodeType']);
        }

        return true;
    }

}

JsonNode.prototype['array'] = undefined;

JsonNode.prototype['bigDecimal'] = undefined;

JsonNode.prototype['bigInteger'] = undefined;

JsonNode.prototype['binary'] = undefined;

JsonNode.prototype['boolean'] = undefined;

JsonNode.prototype['container'] = undefined;

JsonNode.prototype['double'] = undefined;

JsonNode.prototype['embeddedValue'] = undefined;

JsonNode.prototype['empty'] = undefined;

JsonNode.prototype['float'] = undefined;

JsonNode.prototype['floatingPointNumber'] = undefined;

JsonNode.prototype['int'] = undefined;

JsonNode.prototype['integralNumber'] = undefined;

JsonNode.prototype['long'] = undefined;

JsonNode.prototype['missingNode'] = undefined;

JsonNode.prototype['nodeType'] = undefined;

JsonNode.prototype['null'] = undefined;

JsonNode.prototype['number'] = undefined;

JsonNode.prototype['object'] = undefined;

JsonNode.prototype['pojo'] = undefined;

JsonNode.prototype['short'] = undefined;

JsonNode.prototype['string'] = undefined;

JsonNode.prototype['textual'] = undefined;

JsonNode.prototype['valueNode'] = undefined;

JsonNode['NodeTypeEnum'] = {

    "ARRAY": "ARRAY",

    "BINARY": "BINARY",

    "BOOLEAN": "BOOLEAN",

    "MISSING": "MISSING",

    "NULL": "NULL",

    "NUMBER": "NUMBER",

    "OBJECT": "OBJECT",

    "POJO": "POJO",

    "STRING": "STRING"
};

export default JsonNode;
