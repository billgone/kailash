/* tslint:disable */
/* eslint-disable */

import type { DemoSeedSpec } from './DemoSeedSpec';
import {
    instanceOfDemoSeedSpec,
    DemoSeedSpecFromJSON,
    DemoSeedSpecFromJSONTyped,
    DemoSeedSpecToJSON,
} from './DemoSeedSpec';
import type { EsSeedSpec } from './EsSeedSpec';
import {
    instanceOfEsSeedSpec,
    EsSeedSpecFromJSON,
    EsSeedSpecFromJSONTyped,
    EsSeedSpecToJSON,
} from './EsSeedSpec';
import type { MinioSeedSpec } from './MinioSeedSpec';
import {
    instanceOfMinioSeedSpec,
    MinioSeedSpecFromJSON,
    MinioSeedSpecFromJSONTyped,
    MinioSeedSpecToJSON,
} from './MinioSeedSpec';
import type { MysqlSeedSpec } from './MysqlSeedSpec';
import {
    instanceOfMysqlSeedSpec,
    MysqlSeedSpecFromJSON,
    MysqlSeedSpecFromJSONTyped,
    MysqlSeedSpecToJSON,
} from './MysqlSeedSpec';
import type { PgSeedSpec } from './PgSeedSpec';
import {
    instanceOfPgSeedSpec,
    PgSeedSpecFromJSON,
    PgSeedSpecFromJSONTyped,
    PgSeedSpecToJSON,
} from './PgSeedSpec';
import type { RabbitmqSeedSpec } from './RabbitmqSeedSpec';
import {
    instanceOfRabbitmqSeedSpec,
    RabbitmqSeedSpecFromJSON,
    RabbitmqSeedSpecFromJSONTyped,
    RabbitmqSeedSpecToJSON,
} from './RabbitmqSeedSpec';
import type { RedisNsSeedSpec } from './RedisNsSeedSpec';
import {
    instanceOfRedisNsSeedSpec,
    RedisNsSeedSpecFromJSON,
    RedisNsSeedSpecFromJSONTyped,
    RedisNsSeedSpecToJSON,
} from './RedisNsSeedSpec';
import type { RedisPinnedSeedSpec } from './RedisPinnedSeedSpec';
import {
    instanceOfRedisPinnedSeedSpec,
    RedisPinnedSeedSpecFromJSON,
    RedisPinnedSeedSpecFromJSONTyped,
    RedisPinnedSeedSpecToJSON,
} from './RedisPinnedSeedSpec';
import type { RedisSeedSpec } from './RedisSeedSpec';
import {
    instanceOfRedisSeedSpec,
    RedisSeedSpecFromJSON,
    RedisSeedSpecFromJSONTyped,
    RedisSeedSpecToJSON,
} from './RedisSeedSpec';

export type SeedSpec = { category: 'demo' } & DemoSeedSpec | { category: 'elasticsearch' } & EsSeedSpec | { category: 'minio' } & MinioSeedSpec | { category: 'mysql' } & MysqlSeedSpec | { category: 'postgresql' } & PgSeedSpec | { category: 'rabbitmq' } & RabbitmqSeedSpec | { category: 'redis' } & RedisSeedSpec | { category: 'redis-ns' } & RedisNsSeedSpec | { category: 'redis-pinned' } & RedisPinnedSeedSpec;

export function SeedSpecFromJSON(json: any): SeedSpec {
    return SeedSpecFromJSONTyped(json, false);
}

export function SeedSpecFromJSONTyped(json: any, ignoreDiscriminator: boolean): SeedSpec {
    if (json == null) {
        return json;
    }
    switch (json['category']) {
        case 'demo':
            return Object.assign({}, DemoSeedSpecFromJSONTyped(json, true), { category: 'demo' } as const);
        case 'elasticsearch':
            return Object.assign({}, EsSeedSpecFromJSONTyped(json, true), { category: 'elasticsearch' } as const);
        case 'minio':
            return Object.assign({}, MinioSeedSpecFromJSONTyped(json, true), { category: 'minio' } as const);
        case 'mysql':
            return Object.assign({}, MysqlSeedSpecFromJSONTyped(json, true), { category: 'mysql' } as const);
        case 'postgresql':
            return Object.assign({}, PgSeedSpecFromJSONTyped(json, true), { category: 'postgresql' } as const);
        case 'rabbitmq':
            return Object.assign({}, RabbitmqSeedSpecFromJSONTyped(json, true), { category: 'rabbitmq' } as const);
        case 'redis':
            return Object.assign({}, RedisSeedSpecFromJSONTyped(json, true), { category: 'redis' } as const);
        case 'redis-ns':
            return Object.assign({}, RedisNsSeedSpecFromJSONTyped(json, true), { category: 'redis-ns' } as const);
        case 'redis-pinned':
            return Object.assign({}, RedisPinnedSeedSpecFromJSONTyped(json, true), { category: 'redis-pinned' } as const);
        default:
            return json;
    }
}

export function SeedSpecToJSON(json: any): any {
    return SeedSpecToJSONTyped(json, false);
}

export function SeedSpecToJSONTyped(value?: SeedSpec | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }
    switch (value['category']) {
        case 'demo':
            return Object.assign({}, DemoSeedSpecToJSON(value), { 'category': 'demo' } as const);
        case 'elasticsearch':
            return Object.assign({}, EsSeedSpecToJSON(value), { 'category': 'elasticsearch' } as const);
        case 'minio':
            return Object.assign({}, MinioSeedSpecToJSON(value), { 'category': 'minio' } as const);
        case 'mysql':
            return Object.assign({}, MysqlSeedSpecToJSON(value), { 'category': 'mysql' } as const);
        case 'postgresql':
            return Object.assign({}, PgSeedSpecToJSON(value), { 'category': 'postgresql' } as const);
        case 'rabbitmq':
            return Object.assign({}, RabbitmqSeedSpecToJSON(value), { 'category': 'rabbitmq' } as const);
        case 'redis':
            return Object.assign({}, RedisSeedSpecToJSON(value), { 'category': 'redis' } as const);
        case 'redis-ns':
            return Object.assign({}, RedisNsSeedSpecToJSON(value), { 'category': 'redis-ns' } as const);
        case 'redis-pinned':
            return Object.assign({}, RedisPinnedSeedSpecToJSON(value), { 'category': 'redis-pinned' } as const);
        default:
            return value;
    }
}
