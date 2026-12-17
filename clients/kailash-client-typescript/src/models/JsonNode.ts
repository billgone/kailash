/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface JsonNode {

    array?: boolean;

    bigDecimal?: boolean;

    bigInteger?: boolean;

    binary?: boolean;

    _boolean?: boolean;

    container?: boolean;

    _double?: boolean;

    embeddedValue?: boolean;

    empty?: boolean;

    _float?: boolean;

    floatingPointNumber?: boolean;

    _int?: boolean;

    integralNumber?: boolean;

    _long?: boolean;

    missingNode?: boolean;

    nodeType?: JsonNodeNodeTypeEnum;

    _null?: boolean;

    number?: boolean;

    object?: boolean;

    pojo?: boolean;

    _short?: boolean;

    string?: boolean;

    textual?: boolean;

    valueNode?: boolean;
}

export const JsonNodeNodeTypeEnum = {
    Array: 'ARRAY',
    Binary: 'BINARY',
    Boolean: 'BOOLEAN',
    Missing: 'MISSING',
    Null: 'NULL',
    Number: 'NUMBER',
    Object: 'OBJECT',
    Pojo: 'POJO',
    String: 'STRING'
} as const;
export type JsonNodeNodeTypeEnum = typeof JsonNodeNodeTypeEnum[keyof typeof JsonNodeNodeTypeEnum];

export function instanceOfJsonNode(value: object): value is JsonNode {
    return true;
}

export function JsonNodeFromJSON(json: any): JsonNode {
    return JsonNodeFromJSONTyped(json, false);
}

export function JsonNodeFromJSONTyped(json: any, ignoreDiscriminator: boolean): JsonNode {
    if (json == null) {
        return json;
    }
    return {

        'array': json['array'] == null ? undefined : json['array'],
        'bigDecimal': json['bigDecimal'] == null ? undefined : json['bigDecimal'],
        'bigInteger': json['bigInteger'] == null ? undefined : json['bigInteger'],
        'binary': json['binary'] == null ? undefined : json['binary'],
        '_boolean': json['boolean'] == null ? undefined : json['boolean'],
        'container': json['container'] == null ? undefined : json['container'],
        '_double': json['double'] == null ? undefined : json['double'],
        'embeddedValue': json['embeddedValue'] == null ? undefined : json['embeddedValue'],
        'empty': json['empty'] == null ? undefined : json['empty'],
        '_float': json['float'] == null ? undefined : json['float'],
        'floatingPointNumber': json['floatingPointNumber'] == null ? undefined : json['floatingPointNumber'],
        '_int': json['int'] == null ? undefined : json['int'],
        'integralNumber': json['integralNumber'] == null ? undefined : json['integralNumber'],
        '_long': json['long'] == null ? undefined : json['long'],
        'missingNode': json['missingNode'] == null ? undefined : json['missingNode'],
        'nodeType': json['nodeType'] == null ? undefined : json['nodeType'],
        '_null': json['null'] == null ? undefined : json['null'],
        'number': json['number'] == null ? undefined : json['number'],
        'object': json['object'] == null ? undefined : json['object'],
        'pojo': json['pojo'] == null ? undefined : json['pojo'],
        '_short': json['short'] == null ? undefined : json['short'],
        'string': json['string'] == null ? undefined : json['string'],
        'textual': json['textual'] == null ? undefined : json['textual'],
        'valueNode': json['valueNode'] == null ? undefined : json['valueNode'],
    };
}

export function JsonNodeToJSON(json: any): JsonNode {
    return JsonNodeToJSONTyped(json, false);
}

export function JsonNodeToJSONTyped(value?: JsonNode | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'array': value['array'],
        'bigDecimal': value['bigDecimal'],
        'bigInteger': value['bigInteger'],
        'binary': value['binary'],
        'boolean': value['_boolean'],
        'container': value['container'],
        'double': value['_double'],
        'embeddedValue': value['embeddedValue'],
        'empty': value['empty'],
        'float': value['_float'],
        'floatingPointNumber': value['floatingPointNumber'],
        'int': value['_int'],
        'integralNumber': value['integralNumber'],
        'long': value['_long'],
        'missingNode': value['missingNode'],
        'nodeType': value['nodeType'],
        'null': value['_null'],
        'number': value['number'],
        'object': value['object'],
        'pojo': value['pojo'],
        'short': value['_short'],
        'string': value['string'],
        'textual': value['textual'],
        'valueNode': value['valueNode'],
    };
}
