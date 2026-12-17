/* tslint:disable */
/* eslint-disable */

import type { ChromeConnection } from './ChromeConnection';
import {
    instanceOfChromeConnection,
    ChromeConnectionFromJSON,
    ChromeConnectionFromJSONTyped,
    ChromeConnectionToJSON,
} from './ChromeConnection';
import type { DemoConnection } from './DemoConnection';
import {
    instanceOfDemoConnection,
    DemoConnectionFromJSON,
    DemoConnectionFromJSONTyped,
    DemoConnectionToJSON,
} from './DemoConnection';
import type { EsConnection } from './EsConnection';
import {
    instanceOfEsConnection,
    EsConnectionFromJSON,
    EsConnectionFromJSONTyped,
    EsConnectionToJSON,
} from './EsConnection';
import type { HatchetConnection } from './HatchetConnection';
import {
    instanceOfHatchetConnection,
    HatchetConnectionFromJSON,
    HatchetConnectionFromJSONTyped,
    HatchetConnectionToJSON,
} from './HatchetConnection';
import type { MinioConnection } from './MinioConnection';
import {
    instanceOfMinioConnection,
    MinioConnectionFromJSON,
    MinioConnectionFromJSONTyped,
    MinioConnectionToJSON,
} from './MinioConnection';
import type { MysqlConnection } from './MysqlConnection';
import {
    instanceOfMysqlConnection,
    MysqlConnectionFromJSON,
    MysqlConnectionFromJSONTyped,
    MysqlConnectionToJSON,
} from './MysqlConnection';
import type { PgConnection } from './PgConnection';
import {
    instanceOfPgConnection,
    PgConnectionFromJSON,
    PgConnectionFromJSONTyped,
    PgConnectionToJSON,
} from './PgConnection';
import type { RabbitmqConnection } from './RabbitmqConnection';
import {
    instanceOfRabbitmqConnection,
    RabbitmqConnectionFromJSON,
    RabbitmqConnectionFromJSONTyped,
    RabbitmqConnectionToJSON,
} from './RabbitmqConnection';
import type { RedisConnection } from './RedisConnection';
import {
    instanceOfRedisConnection,
    RedisConnectionFromJSON,
    RedisConnectionFromJSONTyped,
    RedisConnectionToJSON,
} from './RedisConnection';
import type { RedisNsConnection } from './RedisNsConnection';
import {
    instanceOfRedisNsConnection,
    RedisNsConnectionFromJSON,
    RedisNsConnectionFromJSONTyped,
    RedisNsConnectionToJSON,
} from './RedisNsConnection';
import type { RedisPinnedConnection } from './RedisPinnedConnection';
import {
    instanceOfRedisPinnedConnection,
    RedisPinnedConnectionFromJSON,
    RedisPinnedConnectionFromJSONTyped,
    RedisPinnedConnectionToJSON,
} from './RedisPinnedConnection';

export type ResourceConnection = { category: 'chrome' } & ChromeConnection | { category: 'demo' } & DemoConnection | { category: 'elasticsearch' } & EsConnection | { category: 'hatchet' } & HatchetConnection | { category: 'minio' } & MinioConnection | { category: 'mysql' } & MysqlConnection | { category: 'postgresql' } & PgConnection | { category: 'rabbitmq' } & RabbitmqConnection | { category: 'redis' } & RedisConnection | { category: 'redis-ns' } & RedisNsConnection | { category: 'redis-pinned' } & RedisPinnedConnection;

export function ResourceConnectionFromJSON(json: any): ResourceConnection {
    return ResourceConnectionFromJSONTyped(json, false);
}

export function ResourceConnectionFromJSONTyped(json: any, ignoreDiscriminator: boolean): ResourceConnection {
    if (json == null) {
        return json;
    }
    switch (json['category']) {
        case 'chrome':
            return Object.assign({}, ChromeConnectionFromJSONTyped(json, true), { category: 'chrome' } as const);
        case 'demo':
            return Object.assign({}, DemoConnectionFromJSONTyped(json, true), { category: 'demo' } as const);
        case 'elasticsearch':
            return Object.assign({}, EsConnectionFromJSONTyped(json, true), { category: 'elasticsearch' } as const);
        case 'hatchet':
            return Object.assign({}, HatchetConnectionFromJSONTyped(json, true), { category: 'hatchet' } as const);
        case 'minio':
            return Object.assign({}, MinioConnectionFromJSONTyped(json, true), { category: 'minio' } as const);
        case 'mysql':
            return Object.assign({}, MysqlConnectionFromJSONTyped(json, true), { category: 'mysql' } as const);
        case 'postgresql':
            return Object.assign({}, PgConnectionFromJSONTyped(json, true), { category: 'postgresql' } as const);
        case 'rabbitmq':
            return Object.assign({}, RabbitmqConnectionFromJSONTyped(json, true), { category: 'rabbitmq' } as const);
        case 'redis':
            return Object.assign({}, RedisConnectionFromJSONTyped(json, true), { category: 'redis' } as const);
        case 'redis-ns':
            return Object.assign({}, RedisNsConnectionFromJSONTyped(json, true), { category: 'redis-ns' } as const);
        case 'redis-pinned':
            return Object.assign({}, RedisPinnedConnectionFromJSONTyped(json, true), { category: 'redis-pinned' } as const);
        default:
            return json;
    }
}

export function ResourceConnectionToJSON(json: any): any {
    return ResourceConnectionToJSONTyped(json, false);
}

export function ResourceConnectionToJSONTyped(value?: ResourceConnection | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }
    switch (value['category']) {
        case 'chrome':
            return Object.assign({}, ChromeConnectionToJSON(value), { 'category': 'chrome' } as const);
        case 'demo':
            return Object.assign({}, DemoConnectionToJSON(value), { 'category': 'demo' } as const);
        case 'elasticsearch':
            return Object.assign({}, EsConnectionToJSON(value), { 'category': 'elasticsearch' } as const);
        case 'hatchet':
            return Object.assign({}, HatchetConnectionToJSON(value), { 'category': 'hatchet' } as const);
        case 'minio':
            return Object.assign({}, MinioConnectionToJSON(value), { 'category': 'minio' } as const);
        case 'mysql':
            return Object.assign({}, MysqlConnectionToJSON(value), { 'category': 'mysql' } as const);
        case 'postgresql':
            return Object.assign({}, PgConnectionToJSON(value), { 'category': 'postgresql' } as const);
        case 'rabbitmq':
            return Object.assign({}, RabbitmqConnectionToJSON(value), { 'category': 'rabbitmq' } as const);
        case 'redis':
            return Object.assign({}, RedisConnectionToJSON(value), { 'category': 'redis' } as const);
        case 'redis-ns':
            return Object.assign({}, RedisNsConnectionToJSON(value), { 'category': 'redis-ns' } as const);
        case 'redis-pinned':
            return Object.assign({}, RedisPinnedConnectionToJSON(value), { 'category': 'redis-pinned' } as const);
        default:
            return value;
    }
}
