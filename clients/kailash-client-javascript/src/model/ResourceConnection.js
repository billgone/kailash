import ApiClient from '../ApiClient';
import ChromeConnection from './ChromeConnection';
import DemoConnection from './DemoConnection';
import EsConnection from './EsConnection';
import HatchetConnection from './HatchetConnection';
import MinioConnection from './MinioConnection';
import MysqlConnection from './MysqlConnection';
import PgConnection from './PgConnection';
import RabbitmqConnection from './RabbitmqConnection';
import RedisConnection from './RedisConnection';
import RedisNsConnection from './RedisNsConnection';
import RedisPinnedConnection from './RedisPinnedConnection';

class ResourceConnection {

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
                case 'chrome':
                    try {
                        ChromeConnection.validateJSON(instance);
                        this.actualInstance = ChromeConnection.constructFromObject(instance);
                        return;
                    } catch(err) {
                        throw new Error("Failed to construct ChromeConnection using discriminator value 'chrome': " + err);
                    }
                case 'demo':
                    try {
                        DemoConnection.validateJSON(instance);
                        this.actualInstance = DemoConnection.constructFromObject(instance);
                        return;
                    } catch(err) {
                        throw new Error("Failed to construct DemoConnection using discriminator value 'demo': " + err);
                    }
                case 'elasticsearch':
                    try {
                        EsConnection.validateJSON(instance);
                        this.actualInstance = EsConnection.constructFromObject(instance);
                        return;
                    } catch(err) {
                        throw new Error("Failed to construct EsConnection using discriminator value 'elasticsearch': " + err);
                    }
                case 'hatchet':
                    try {
                        HatchetConnection.validateJSON(instance);
                        this.actualInstance = HatchetConnection.constructFromObject(instance);
                        return;
                    } catch(err) {
                        throw new Error("Failed to construct HatchetConnection using discriminator value 'hatchet': " + err);
                    }
                case 'minio':
                    try {
                        MinioConnection.validateJSON(instance);
                        this.actualInstance = MinioConnection.constructFromObject(instance);
                        return;
                    } catch(err) {
                        throw new Error("Failed to construct MinioConnection using discriminator value 'minio': " + err);
                    }
                case 'mysql':
                    try {
                        MysqlConnection.validateJSON(instance);
                        this.actualInstance = MysqlConnection.constructFromObject(instance);
                        return;
                    } catch(err) {
                        throw new Error("Failed to construct MysqlConnection using discriminator value 'mysql': " + err);
                    }
                case 'postgresql':
                    try {
                        PgConnection.validateJSON(instance);
                        this.actualInstance = PgConnection.constructFromObject(instance);
                        return;
                    } catch(err) {
                        throw new Error("Failed to construct PgConnection using discriminator value 'postgresql': " + err);
                    }
                case 'rabbitmq':
                    try {
                        RabbitmqConnection.validateJSON(instance);
                        this.actualInstance = RabbitmqConnection.constructFromObject(instance);
                        return;
                    } catch(err) {
                        throw new Error("Failed to construct RabbitmqConnection using discriminator value 'rabbitmq': " + err);
                    }
                case 'redis':
                    try {
                        RedisConnection.validateJSON(instance);
                        this.actualInstance = RedisConnection.constructFromObject(instance);
                        return;
                    } catch(err) {
                        throw new Error("Failed to construct RedisConnection using discriminator value 'redis': " + err);
                    }
                case 'redis-ns':
                    try {
                        RedisNsConnection.validateJSON(instance);
                        this.actualInstance = RedisNsConnection.constructFromObject(instance);
                        return;
                    } catch(err) {
                        throw new Error("Failed to construct RedisNsConnection using discriminator value 'redis-ns': " + err);
                    }
                case 'redis-pinned':
                    try {
                        RedisPinnedConnection.validateJSON(instance);
                        this.actualInstance = RedisPinnedConnection.constructFromObject(instance);
                        return;
                    } catch(err) {
                        throw new Error("Failed to construct RedisPinnedConnection using discriminator value 'redis-pinned': " + err);
                    }
                default:
                    throw new Error("Unrecognized discriminator value '" + discriminatorValue + "' constructing `ResourceConnection`. Expected one of: chrome, demo, elasticsearch, hatchet, minio, mysql, postgresql, rabbitmq, redis, redis-ns, redis-pinned.");
            }
        }

        try {
            if (instance instanceof ChromeConnection) {
                this.actualInstance = instance;
            } else {

                ChromeConnection.validateJSON(instance);

                this.actualInstance = ChromeConnection.constructFromObject(instance);
            }
            match++;
        } catch(err) {

            errorMessages.push("Failed to construct ChromeConnection: " + err)
        }

        try {
            if (instance instanceof DemoConnection) {
                this.actualInstance = instance;
            } else {

                DemoConnection.validateJSON(instance);

                this.actualInstance = DemoConnection.constructFromObject(instance);
            }
            match++;
        } catch(err) {

            errorMessages.push("Failed to construct DemoConnection: " + err)
        }

        try {
            if (instance instanceof EsConnection) {
                this.actualInstance = instance;
            } else {

                EsConnection.validateJSON(instance);

                this.actualInstance = EsConnection.constructFromObject(instance);
            }
            match++;
        } catch(err) {

            errorMessages.push("Failed to construct EsConnection: " + err)
        }

        try {
            if (instance instanceof HatchetConnection) {
                this.actualInstance = instance;
            } else {

                HatchetConnection.validateJSON(instance);

                this.actualInstance = HatchetConnection.constructFromObject(instance);
            }
            match++;
        } catch(err) {

            errorMessages.push("Failed to construct HatchetConnection: " + err)
        }

        try {
            if (instance instanceof MinioConnection) {
                this.actualInstance = instance;
            } else {

                MinioConnection.validateJSON(instance);

                this.actualInstance = MinioConnection.constructFromObject(instance);
            }
            match++;
        } catch(err) {

            errorMessages.push("Failed to construct MinioConnection: " + err)
        }

        try {
            if (instance instanceof MysqlConnection) {
                this.actualInstance = instance;
            } else {

                MysqlConnection.validateJSON(instance);

                this.actualInstance = MysqlConnection.constructFromObject(instance);
            }
            match++;
        } catch(err) {

            errorMessages.push("Failed to construct MysqlConnection: " + err)
        }

        try {
            if (instance instanceof PgConnection) {
                this.actualInstance = instance;
            } else {

                PgConnection.validateJSON(instance);

                this.actualInstance = PgConnection.constructFromObject(instance);
            }
            match++;
        } catch(err) {

            errorMessages.push("Failed to construct PgConnection: " + err)
        }

        try {
            if (instance instanceof RabbitmqConnection) {
                this.actualInstance = instance;
            } else {

                RabbitmqConnection.validateJSON(instance);

                this.actualInstance = RabbitmqConnection.constructFromObject(instance);
            }
            match++;
        } catch(err) {

            errorMessages.push("Failed to construct RabbitmqConnection: " + err)
        }

        try {
            if (instance instanceof RedisConnection) {
                this.actualInstance = instance;
            } else {

                RedisConnection.validateJSON(instance);

                this.actualInstance = RedisConnection.constructFromObject(instance);
            }
            match++;
        } catch(err) {

            errorMessages.push("Failed to construct RedisConnection: " + err)
        }

        try {
            if (instance instanceof RedisNsConnection) {
                this.actualInstance = instance;
            } else {

                RedisNsConnection.validateJSON(instance);

                this.actualInstance = RedisNsConnection.constructFromObject(instance);
            }
            match++;
        } catch(err) {

            errorMessages.push("Failed to construct RedisNsConnection: " + err)
        }

        try {
            if (instance instanceof RedisPinnedConnection) {
                this.actualInstance = instance;
            } else {

                RedisPinnedConnection.validateJSON(instance);

                this.actualInstance = RedisPinnedConnection.constructFromObject(instance);
            }
            match++;
        } catch(err) {

            errorMessages.push("Failed to construct RedisPinnedConnection: " + err)
        }

        if (match > 1) {
            throw new Error("Multiple matches found constructing `ResourceConnection` with oneOf schemas ChromeConnection, DemoConnection, EsConnection, HatchetConnection, MinioConnection, MysqlConnection, PgConnection, RabbitmqConnection, RedisConnection, RedisNsConnection, RedisPinnedConnection. Input: " + JSON.stringify(instance));
        } else if (match === 0) {
            this.actualInstance = null;
            throw new Error("No match found constructing `ResourceConnection` with oneOf schemas ChromeConnection, DemoConnection, EsConnection, HatchetConnection, MinioConnection, MysqlConnection, PgConnection, RabbitmqConnection, RedisConnection, RedisNsConnection, RedisPinnedConnection. Details: " +
                            errorMessages.join(", "));
        } else {

        }
    }

    static constructFromObject(data, obj) {
        return new ResourceConnection(data);
    }

    getActualInstance() {
        return this.actualInstance;
    }

    setActualInstance(obj) {
       this.actualInstance = ResourceConnection.constructFromObject(obj).getActualInstance();
    }

    toJSON = function(){
        return this.getActualInstance();
    }

    static fromJSON = function(json_string){
        return ResourceConnection.constructFromObject(JSON.parse(json_string));
    }
}

ResourceConnection.prototype['category'] = 'redis-pinned';

ResourceConnection.prototype['host'] = undefined;

ResourceConnection.prototype['path'] = undefined;

ResourceConnection.prototype['port'] = undefined;

ResourceConnection.prototype['scheme'] = undefined;

ResourceConnection.prototype['managementUrl'] = undefined;

ResourceConnection.prototype['database'] = undefined;

ResourceConnection.prototype['parameters'] = undefined;

ResourceConnection.prototype['searchPath'] = undefined;

ResourceConnection.prototype['vhost'] = undefined;

ResourceConnection.prototype['channelPrefix'] = undefined;

ResourceConnection.prototype['db'] = undefined;

ResourceConnection.OneOf = ["ChromeConnection", "DemoConnection", "EsConnection", "HatchetConnection", "MinioConnection", "MysqlConnection", "PgConnection", "RabbitmqConnection", "RedisConnection", "RedisNsConnection", "RedisPinnedConnection"];

export default ResourceConnection;
