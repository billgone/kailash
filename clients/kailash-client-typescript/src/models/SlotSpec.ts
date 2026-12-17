/* tslint:disable */
/* eslint-disable */

import type { ChromeSlotSpec } from './ChromeSlotSpec';
import {
    instanceOfChromeSlotSpec,
    ChromeSlotSpecFromJSON,
    ChromeSlotSpecFromJSONTyped,
    ChromeSlotSpecToJSON,
} from './ChromeSlotSpec';
import type { DemoSlotSpec } from './DemoSlotSpec';
import {
    instanceOfDemoSlotSpec,
    DemoSlotSpecFromJSON,
    DemoSlotSpecFromJSONTyped,
    DemoSlotSpecToJSON,
} from './DemoSlotSpec';
import type { EsSlotSpec } from './EsSlotSpec';
import {
    instanceOfEsSlotSpec,
    EsSlotSpecFromJSON,
    EsSlotSpecFromJSONTyped,
    EsSlotSpecToJSON,
} from './EsSlotSpec';
import type { HatchetSlotSpec } from './HatchetSlotSpec';
import {
    instanceOfHatchetSlotSpec,
    HatchetSlotSpecFromJSON,
    HatchetSlotSpecFromJSONTyped,
    HatchetSlotSpecToJSON,
} from './HatchetSlotSpec';
import type { MinioSlotSpec } from './MinioSlotSpec';
import {
    instanceOfMinioSlotSpec,
    MinioSlotSpecFromJSON,
    MinioSlotSpecFromJSONTyped,
    MinioSlotSpecToJSON,
} from './MinioSlotSpec';
import type { MysqlSlotSpec } from './MysqlSlotSpec';
import {
    instanceOfMysqlSlotSpec,
    MysqlSlotSpecFromJSON,
    MysqlSlotSpecFromJSONTyped,
    MysqlSlotSpecToJSON,
} from './MysqlSlotSpec';
import type { PgSlotSpec } from './PgSlotSpec';
import {
    instanceOfPgSlotSpec,
    PgSlotSpecFromJSON,
    PgSlotSpecFromJSONTyped,
    PgSlotSpecToJSON,
} from './PgSlotSpec';
import type { RabbitmqSlotSpec } from './RabbitmqSlotSpec';
import {
    instanceOfRabbitmqSlotSpec,
    RabbitmqSlotSpecFromJSON,
    RabbitmqSlotSpecFromJSONTyped,
    RabbitmqSlotSpecToJSON,
} from './RabbitmqSlotSpec';
import type { RedisNsSlotSpec } from './RedisNsSlotSpec';
import {
    instanceOfRedisNsSlotSpec,
    RedisNsSlotSpecFromJSON,
    RedisNsSlotSpecFromJSONTyped,
    RedisNsSlotSpecToJSON,
} from './RedisNsSlotSpec';
import type { RedisPinnedSlotSpec } from './RedisPinnedSlotSpec';
import {
    instanceOfRedisPinnedSlotSpec,
    RedisPinnedSlotSpecFromJSON,
    RedisPinnedSlotSpecFromJSONTyped,
    RedisPinnedSlotSpecToJSON,
} from './RedisPinnedSlotSpec';
import type { RedisSlotSpec } from './RedisSlotSpec';
import {
    instanceOfRedisSlotSpec,
    RedisSlotSpecFromJSON,
    RedisSlotSpecFromJSONTyped,
    RedisSlotSpecToJSON,
} from './RedisSlotSpec';

export type SlotSpec = { category: 'chrome' } & ChromeSlotSpec | { category: 'demo' } & DemoSlotSpec | { category: 'elasticsearch' } & EsSlotSpec | { category: 'hatchet' } & HatchetSlotSpec | { category: 'minio' } & MinioSlotSpec | { category: 'mysql' } & MysqlSlotSpec | { category: 'postgresql' } & PgSlotSpec | { category: 'rabbitmq' } & RabbitmqSlotSpec | { category: 'redis' } & RedisSlotSpec | { category: 'redis-ns' } & RedisNsSlotSpec | { category: 'redis-pinned' } & RedisPinnedSlotSpec;

export function SlotSpecFromJSON(json: any): SlotSpec {
    return SlotSpecFromJSONTyped(json, false);
}

export function SlotSpecFromJSONTyped(json: any, ignoreDiscriminator: boolean): SlotSpec {
    if (json == null) {
        return json;
    }
    switch (json['category']) {
        case 'chrome':
            return Object.assign({}, ChromeSlotSpecFromJSONTyped(json, true), { category: 'chrome' } as const);
        case 'demo':
            return Object.assign({}, DemoSlotSpecFromJSONTyped(json, true), { category: 'demo' } as const);
        case 'elasticsearch':
            return Object.assign({}, EsSlotSpecFromJSONTyped(json, true), { category: 'elasticsearch' } as const);
        case 'hatchet':
            return Object.assign({}, HatchetSlotSpecFromJSONTyped(json, true), { category: 'hatchet' } as const);
        case 'minio':
            return Object.assign({}, MinioSlotSpecFromJSONTyped(json, true), { category: 'minio' } as const);
        case 'mysql':
            return Object.assign({}, MysqlSlotSpecFromJSONTyped(json, true), { category: 'mysql' } as const);
        case 'postgresql':
            return Object.assign({}, PgSlotSpecFromJSONTyped(json, true), { category: 'postgresql' } as const);
        case 'rabbitmq':
            return Object.assign({}, RabbitmqSlotSpecFromJSONTyped(json, true), { category: 'rabbitmq' } as const);
        case 'redis':
            return Object.assign({}, RedisSlotSpecFromJSONTyped(json, true), { category: 'redis' } as const);
        case 'redis-ns':
            return Object.assign({}, RedisNsSlotSpecFromJSONTyped(json, true), { category: 'redis-ns' } as const);
        case 'redis-pinned':
            return Object.assign({}, RedisPinnedSlotSpecFromJSONTyped(json, true), { category: 'redis-pinned' } as const);
        default:
            return json;
    }
}

export function SlotSpecToJSON(json: any): any {
    return SlotSpecToJSONTyped(json, false);
}

export function SlotSpecToJSONTyped(value?: SlotSpec | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }
    switch (value['category']) {
        case 'chrome':
            return Object.assign({}, ChromeSlotSpecToJSON(value), { 'category': 'chrome' } as const);
        case 'demo':
            return Object.assign({}, DemoSlotSpecToJSON(value), { 'category': 'demo' } as const);
        case 'elasticsearch':
            return Object.assign({}, EsSlotSpecToJSON(value), { 'category': 'elasticsearch' } as const);
        case 'hatchet':
            return Object.assign({}, HatchetSlotSpecToJSON(value), { 'category': 'hatchet' } as const);
        case 'minio':
            return Object.assign({}, MinioSlotSpecToJSON(value), { 'category': 'minio' } as const);
        case 'mysql':
            return Object.assign({}, MysqlSlotSpecToJSON(value), { 'category': 'mysql' } as const);
        case 'postgresql':
            return Object.assign({}, PgSlotSpecToJSON(value), { 'category': 'postgresql' } as const);
        case 'rabbitmq':
            return Object.assign({}, RabbitmqSlotSpecToJSON(value), { 'category': 'rabbitmq' } as const);
        case 'redis':
            return Object.assign({}, RedisSlotSpecToJSON(value), { 'category': 'redis' } as const);
        case 'redis-ns':
            return Object.assign({}, RedisNsSlotSpecToJSON(value), { 'category': 'redis-ns' } as const);
        case 'redis-pinned':
            return Object.assign({}, RedisPinnedSlotSpecToJSON(value), { 'category': 'redis-pinned' } as const);
        default:
            return value;
    }
}
