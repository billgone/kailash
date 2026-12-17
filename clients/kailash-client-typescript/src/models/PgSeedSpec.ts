/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface PgSeedSpec {

    category?: string;

    seedSql?: Array<string>;
}

export function instanceOfPgSeedSpec(value: object): value is PgSeedSpec {
    return true;
}

export function PgSeedSpecFromJSON(json: any): PgSeedSpec {
    return PgSeedSpecFromJSONTyped(json, false);
}

export function PgSeedSpecFromJSONTyped(json: any, ignoreDiscriminator: boolean): PgSeedSpec {
    if (json == null) {
        return json;
    }
    return {

        'category': json['category'] == null ? undefined : json['category'],
        'seedSql': json['seedSql'] == null ? undefined : json['seedSql'],
    };
}

export function PgSeedSpecToJSON(json: any): PgSeedSpec {
    return PgSeedSpecToJSONTyped(json, false);
}

export function PgSeedSpecToJSONTyped(value?: PgSeedSpec | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'category': value['category'],
        'seedSql': value['seedSql'],
    };
}
