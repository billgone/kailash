import ApiClient from '../ApiClient';
import BindingDecl from './BindingDecl';
import DemoSeedSpec from './DemoSeedSpec';
import EsSeedSpec from './EsSeedSpec';
import ExchangeDecl from './ExchangeDecl';
import MinioSeedSpec from './MinioSeedSpec';
import MysqlSeedSpec from './MysqlSeedSpec';
import PgSeedSpec from './PgSeedSpec';
import QueueDecl from './QueueDecl';
import RabbitmqSeedSpec from './RabbitmqSeedSpec';
import RedisNsSeedSpec from './RedisNsSeedSpec';
import RedisPinnedSeedSpec from './RedisPinnedSeedSpec';
import RedisSeedSpec from './RedisSeedSpec';
import SeedEntry from './SeedEntry';

class SeedSpec {

    constructor(instance = null) {
        if (instance === null) {
            this.actualInstance = null;
            return;
        }
        var match = 0;
        var errorMessages = [];

        if (instance && typeof instance === 'object' && instance['category'] !== undefined) {
            var discriminatorValue = instance['category'];
            switch (discriminatorValue) {
                case 'demo':
                    try {
                        DemoSeedSpec.validateJSON(instance);
                        this.actualInstance = DemoSeedSpec.constructFromObject(instance);
                        return;
                    } catch(err) {
                        throw new Error("Failed to construct DemoSeedSpec using discriminator value 'demo': " + err);
                    }
                case 'elasticsearch':
                    try {
                        EsSeedSpec.validateJSON(instance);
                        this.actualInstance = EsSeedSpec.constructFromObject(instance);
                        return;
                    } catch(err) {
                        throw new Error("Failed to construct EsSeedSpec using discriminator value 'elasticsearch': " + err);
                    }
                case 'minio':
                    try {
                        MinioSeedSpec.validateJSON(instance);
                        this.actualInstance = MinioSeedSpec.constructFromObject(instance);
                        return;
                    } catch(err) {
                        throw new Error("Failed to construct MinioSeedSpec using discriminator value 'minio': " + err);
                    }
                case 'mysql':
                    try {
                        MysqlSeedSpec.validateJSON(instance);
                        this.actualInstance = MysqlSeedSpec.constructFromObject(instance);
                        return;
                    } catch(err) {
                        throw new Error("Failed to construct MysqlSeedSpec using discriminator value 'mysql': " + err);
                    }
                case 'postgresql':
                    try {
                        PgSeedSpec.validateJSON(instance);
                        this.actualInstance = PgSeedSpec.constructFromObject(instance);
                        return;
                    } catch(err) {
                        throw new Error("Failed to construct PgSeedSpec using discriminator value 'postgresql': " + err);
                    }
                case 'rabbitmq':
                    try {
                        RabbitmqSeedSpec.validateJSON(instance);
                        this.actualInstance = RabbitmqSeedSpec.constructFromObject(instance);
                        return;
                    } catch(err) {
                        throw new Error("Failed to construct RabbitmqSeedSpec using discriminator value 'rabbitmq': " + err);
                    }
                case 'redis':
                    try {
                        RedisSeedSpec.validateJSON(instance);
                        this.actualInstance = RedisSeedSpec.constructFromObject(instance);
                        return;
                    } catch(err) {
                        throw new Error("Failed to construct RedisSeedSpec using discriminator value 'redis': " + err);
                    }
                case 'redis-ns':
                    try {
                        RedisNsSeedSpec.validateJSON(instance);
                        this.actualInstance = RedisNsSeedSpec.constructFromObject(instance);
                        return;
                    } catch(err) {
                        throw new Error("Failed to construct RedisNsSeedSpec using discriminator value 'redis-ns': " + err);
                    }
                case 'redis-pinned':
                    try {
                        RedisPinnedSeedSpec.validateJSON(instance);
                        this.actualInstance = RedisPinnedSeedSpec.constructFromObject(instance);
                        return;
                    } catch(err) {
                        throw new Error("Failed to construct RedisPinnedSeedSpec using discriminator value 'redis-pinned': " + err);
                    }
                default:
                    throw new Error("Unrecognized discriminator value '" + discriminatorValue + "' constructing `SeedSpec`. Expected one of: demo, elasticsearch, minio, mysql, postgresql, rabbitmq, redis, redis-ns, redis-pinned.");
            }
        }

        try {
            if (instance instanceof DemoSeedSpec) {
                this.actualInstance = instance;
            } else {

                DemoSeedSpec.validateJSON(instance);

                this.actualInstance = DemoSeedSpec.constructFromObject(instance);
            }
            match++;
        } catch(err) {

            errorMessages.push("Failed to construct DemoSeedSpec: " + err)
        }

        try {
            if (instance instanceof EsSeedSpec) {
                this.actualInstance = instance;
            } else {

                EsSeedSpec.validateJSON(instance);

                this.actualInstance = EsSeedSpec.constructFromObject(instance);
            }
            match++;
        } catch(err) {

            errorMessages.push("Failed to construct EsSeedSpec: " + err)
        }

        try {
            if (instance instanceof MinioSeedSpec) {
                this.actualInstance = instance;
            } else {

                MinioSeedSpec.validateJSON(instance);

                this.actualInstance = MinioSeedSpec.constructFromObject(instance);
            }
            match++;
        } catch(err) {

            errorMessages.push("Failed to construct MinioSeedSpec: " + err)
        }

        try {
            if (instance instanceof MysqlSeedSpec) {
                this.actualInstance = instance;
            } else {

                MysqlSeedSpec.validateJSON(instance);

                this.actualInstance = MysqlSeedSpec.constructFromObject(instance);
            }
            match++;
        } catch(err) {

            errorMessages.push("Failed to construct MysqlSeedSpec: " + err)
        }

        try {
            if (instance instanceof PgSeedSpec) {
                this.actualInstance = instance;
            } else {

                PgSeedSpec.validateJSON(instance);

                this.actualInstance = PgSeedSpec.constructFromObject(instance);
            }
            match++;
        } catch(err) {

            errorMessages.push("Failed to construct PgSeedSpec: " + err)
        }

        try {
            if (instance instanceof RabbitmqSeedSpec) {
                this.actualInstance = instance;
            } else {

                RabbitmqSeedSpec.validateJSON(instance);

                this.actualInstance = RabbitmqSeedSpec.constructFromObject(instance);
            }
            match++;
        } catch(err) {

            errorMessages.push("Failed to construct RabbitmqSeedSpec: " + err)
        }

        try {
            if (instance instanceof RedisSeedSpec) {
                this.actualInstance = instance;
            } else {

                RedisSeedSpec.validateJSON(instance);

                this.actualInstance = RedisSeedSpec.constructFromObject(instance);
            }
            match++;
        } catch(err) {

            errorMessages.push("Failed to construct RedisSeedSpec: " + err)
        }

        try {
            if (instance instanceof RedisNsSeedSpec) {
                this.actualInstance = instance;
            } else {

                RedisNsSeedSpec.validateJSON(instance);

                this.actualInstance = RedisNsSeedSpec.constructFromObject(instance);
            }
            match++;
        } catch(err) {

            errorMessages.push("Failed to construct RedisNsSeedSpec: " + err)
        }

        try {
            if (instance instanceof RedisPinnedSeedSpec) {
                this.actualInstance = instance;
            } else {

                RedisPinnedSeedSpec.validateJSON(instance);

                this.actualInstance = RedisPinnedSeedSpec.constructFromObject(instance);
            }
            match++;
        } catch(err) {

            errorMessages.push("Failed to construct RedisPinnedSeedSpec: " + err)
        }

        if (match > 1) {
            throw new Error("Multiple matches found constructing `SeedSpec` with oneOf schemas DemoSeedSpec, EsSeedSpec, MinioSeedSpec, MysqlSeedSpec, PgSeedSpec, RabbitmqSeedSpec, RedisNsSeedSpec, RedisPinnedSeedSpec, RedisSeedSpec. Input: " + JSON.stringify(instance));
        } else if (match === 0) {
            this.actualInstance = null;
            throw new Error("No match found constructing `SeedSpec` with oneOf schemas DemoSeedSpec, EsSeedSpec, MinioSeedSpec, MysqlSeedSpec, PgSeedSpec, RabbitmqSeedSpec, RedisNsSeedSpec, RedisPinnedSeedSpec, RedisSeedSpec. Details: " +
                            errorMessages.join(", "));
        } else {

        }
    }

    static constructFromObject(data, obj) {
        return new SeedSpec(data);
    }

    getActualInstance() {
        return this.actualInstance;
    }

    setActualInstance(obj) {
       this.actualInstance = SeedSpec.constructFromObject(obj).getActualInstance();
    }

    toJSON = function(){
        return this.getActualInstance();
    }

    static fromJSON = function(json_string){
        return SeedSpec.constructFromObject(JSON.parse(json_string));
    }
}

SeedSpec.prototype['category'] = 'redis-pinned';

SeedSpec.prototype['entries'] = undefined;

SeedSpec.prototype['seedDocs'] = undefined;

SeedSpec.prototype['seedSql'] = undefined;

SeedSpec.prototype['bindings'] = undefined;

SeedSpec.prototype['exchanges'] = undefined;

SeedSpec.prototype['queues'] = undefined;

SeedSpec.OneOf = ["DemoSeedSpec", "EsSeedSpec", "MinioSeedSpec", "MysqlSeedSpec", "PgSeedSpec", "RabbitmqSeedSpec", "RedisNsSeedSpec", "RedisPinnedSeedSpec", "RedisSeedSpec"];

export default SeedSpec;
