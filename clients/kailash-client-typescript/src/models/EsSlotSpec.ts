/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';
import type { PoolSpec } from './PoolSpec';
import {
    PoolSpecFromJSON,
    PoolSpecFromJSONTyped,
    PoolSpecToJSON,
    PoolSpecToJSONTyped,
} from './PoolSpec';
import type { EsSeedSpec } from './EsSeedSpec';
import {
    EsSeedSpecFromJSON,
    EsSeedSpecFromJSONTyped,
    EsSeedSpecToJSON,
    EsSeedSpecToJSONTyped,
} from './EsSeedSpec';
import type { SlotCredentials } from './SlotCredentials';
import {
    SlotCredentialsFromJSON,
    SlotCredentialsFromJSONTyped,
    SlotCredentialsToJSON,
    SlotCredentialsToJSONTyped,
} from './SlotCredentials';
import type { EsTemplateDeclaration } from './EsTemplateDeclaration';
import {
    EsTemplateDeclarationFromJSON,
    EsTemplateDeclarationFromJSONTyped,
    EsTemplateDeclarationToJSON,
    EsTemplateDeclarationToJSONTyped,
} from './EsTemplateDeclaration';
import type { JsonNode } from './JsonNode';
import {
    JsonNodeFromJSON,
    JsonNodeFromJSONTyped,
    JsonNodeToJSON,
    JsonNodeToJSONTyped,
} from './JsonNode';

export interface EsSlotSpec {

    callerApp: string;

    callerRun: string;

    category?: string;

    indexConfig?: JsonNode;

    indexSuffix?: string;

    pool?: PoolSpec;

    precreateResource?: boolean;

    requestedCredentials?: SlotCredentials;

    seed?: EsSeedSpec;

    templates?: Array<EsTemplateDeclaration>;

    timeoutSeconds: number;

    version?: string;
}

export function instanceOfEsSlotSpec(value: object): value is EsSlotSpec {
    if (!('callerApp' in value) || value['callerApp'] === undefined) return false;
    if (!('callerRun' in value) || value['callerRun'] === undefined) return false;
    if (!('timeoutSeconds' in value) || value['timeoutSeconds'] === undefined) return false;
    return true;
}

export function EsSlotSpecFromJSON(json: any): EsSlotSpec {
    return EsSlotSpecFromJSONTyped(json, false);
}

export function EsSlotSpecFromJSONTyped(json: any, ignoreDiscriminator: boolean): EsSlotSpec {
    if (json == null) {
        return json;
    }
    return {

        'callerApp': json['callerApp'],
        'callerRun': json['callerRun'],
        'category': json['category'] == null ? undefined : json['category'],
        'indexConfig': json['indexConfig'] == null ? undefined : JsonNodeFromJSON(json['indexConfig']),
        'indexSuffix': json['indexSuffix'] == null ? undefined : json['indexSuffix'],
        'pool': json['pool'] == null ? undefined : PoolSpecFromJSON(json['pool']),
        'precreateResource': json['precreateResource'] == null ? undefined : json['precreateResource'],
        'requestedCredentials': json['requestedCredentials'] == null ? undefined : SlotCredentialsFromJSON(json['requestedCredentials']),
        'seed': json['seed'] == null ? undefined : EsSeedSpecFromJSON(json['seed']),
        'templates': json['templates'] == null ? undefined : ((json['templates'] as Array<any>).map(EsTemplateDeclarationFromJSON)),
        'timeoutSeconds': json['timeoutSeconds'],
        'version': json['version'] == null ? undefined : json['version'],
    };
}

export function EsSlotSpecToJSON(json: any): EsSlotSpec {
    return EsSlotSpecToJSONTyped(json, false);
}

export function EsSlotSpecToJSONTyped(value?: EsSlotSpec | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'callerApp': value['callerApp'],
        'callerRun': value['callerRun'],
        'category': value['category'],
        'indexConfig': JsonNodeToJSON(value['indexConfig']),
        'indexSuffix': value['indexSuffix'],
        'pool': PoolSpecToJSON(value['pool']),
        'precreateResource': value['precreateResource'],
        'requestedCredentials': SlotCredentialsToJSON(value['requestedCredentials']),
        'seed': EsSeedSpecToJSON(value['seed']),
        'templates': value['templates'] == null ? undefined : ((value['templates'] as Array<any>).map(EsTemplateDeclarationToJSON)),
        'timeoutSeconds': value['timeoutSeconds'],
        'version': value['version'],
    };
}
