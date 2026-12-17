/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';
import type { ExchangeDecl } from './ExchangeDecl';
import {
    ExchangeDeclFromJSON,
    ExchangeDeclFromJSONTyped,
    ExchangeDeclToJSON,
    ExchangeDeclToJSONTyped,
} from './ExchangeDecl';
import type { QueueDecl } from './QueueDecl';
import {
    QueueDeclFromJSON,
    QueueDeclFromJSONTyped,
    QueueDeclToJSON,
    QueueDeclToJSONTyped,
} from './QueueDecl';
import type { BindingDecl } from './BindingDecl';
import {
    BindingDeclFromJSON,
    BindingDeclFromJSONTyped,
    BindingDeclToJSON,
    BindingDeclToJSONTyped,
} from './BindingDecl';

export interface RabbitmqSeedSpec {

    bindings?: Array<BindingDecl>;

    category?: string;

    exchanges?: Array<ExchangeDecl>;

    queues?: Array<QueueDecl>;
}

export function instanceOfRabbitmqSeedSpec(value: object): value is RabbitmqSeedSpec {
    return true;
}

export function RabbitmqSeedSpecFromJSON(json: any): RabbitmqSeedSpec {
    return RabbitmqSeedSpecFromJSONTyped(json, false);
}

export function RabbitmqSeedSpecFromJSONTyped(json: any, ignoreDiscriminator: boolean): RabbitmqSeedSpec {
    if (json == null) {
        return json;
    }
    return {

        'bindings': json['bindings'] == null ? undefined : ((json['bindings'] as Array<any>).map(BindingDeclFromJSON)),
        'category': json['category'] == null ? undefined : json['category'],
        'exchanges': json['exchanges'] == null ? undefined : ((json['exchanges'] as Array<any>).map(ExchangeDeclFromJSON)),
        'queues': json['queues'] == null ? undefined : ((json['queues'] as Array<any>).map(QueueDeclFromJSON)),
    };
}

export function RabbitmqSeedSpecToJSON(json: any): RabbitmqSeedSpec {
    return RabbitmqSeedSpecToJSONTyped(json, false);
}

export function RabbitmqSeedSpecToJSONTyped(value?: RabbitmqSeedSpec | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'bindings': value['bindings'] == null ? undefined : ((value['bindings'] as Array<any>).map(BindingDeclToJSON)),
        'category': value['category'],
        'exchanges': value['exchanges'] == null ? undefined : ((value['exchanges'] as Array<any>).map(ExchangeDeclToJSON)),
        'queues': value['queues'] == null ? undefined : ((value['queues'] as Array<any>).map(QueueDeclToJSON)),
    };
}
