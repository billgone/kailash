import ApiClient from '../ApiClient';
import ChromeSlotSpec from './ChromeSlotSpec';
import DemoSlotSpec from './DemoSlotSpec';
import EsSlotSpec from './EsSlotSpec';
import EsTemplateDeclaration from './EsTemplateDeclaration';
import HatchetSlotSpec from './HatchetSlotSpec';
import JsonNode from './JsonNode';
import MinioSlotSpec from './MinioSlotSpec';
import MysqlSlotSpec from './MysqlSlotSpec';
import PgSlotSpec from './PgSlotSpec';
import PoolSpec from './PoolSpec';
import RabbitmqSlotSpec from './RabbitmqSlotSpec';
import RedisNsSlotSpec from './RedisNsSlotSpec';
import RedisPinnedSeedSpec from './RedisPinnedSeedSpec';
import RedisPinnedSlotSpec from './RedisPinnedSlotSpec';
import RedisSlotSpec from './RedisSlotSpec';
import SlotCredentials from './SlotCredentials';

class SlotSpec {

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
                        ChromeSlotSpec.validateJSON(instance);
                        this.actualInstance = ChromeSlotSpec.constructFromObject(instance);
                        return;
                    } catch(err) {
                        throw new Error("Failed to construct ChromeSlotSpec using discriminator value 'chrome': " + err);
                    }
                case 'demo':
                    try {
                        DemoSlotSpec.validateJSON(instance);
                        this.actualInstance = DemoSlotSpec.constructFromObject(instance);
                        return;
                    } catch(err) {
                        throw new Error("Failed to construct DemoSlotSpec using discriminator value 'demo': " + err);
                    }
                case 'elasticsearch':
                    try {
                        EsSlotSpec.validateJSON(instance);
                        this.actualInstance = EsSlotSpec.constructFromObject(instance);
                        return;
                    } catch(err) {
                        throw new Error("Failed to construct EsSlotSpec using discriminator value 'elasticsearch': " + err);
                    }
                case 'hatchet':
                    try {
                        HatchetSlotSpec.validateJSON(instance);
                        this.actualInstance = HatchetSlotSpec.constructFromObject(instance);
                        return;
                    } catch(err) {
                        throw new Error("Failed to construct HatchetSlotSpec using discriminator value 'hatchet': " + err);
                    }
                case 'minio':
                    try {
                        MinioSlotSpec.validateJSON(instance);
                        this.actualInstance = MinioSlotSpec.constructFromObject(instance);
                        return;
                    } catch(err) {
                        throw new Error("Failed to construct MinioSlotSpec using discriminator value 'minio': " + err);
                    }
                case 'mysql':
                    try {
                        MysqlSlotSpec.validateJSON(instance);
                        this.actualInstance = MysqlSlotSpec.constructFromObject(instance);
                        return;
                    } catch(err) {
                        throw new Error("Failed to construct MysqlSlotSpec using discriminator value 'mysql': " + err);
                    }
                case 'postgresql':
                    try {
                        PgSlotSpec.validateJSON(instance);
                        this.actualInstance = PgSlotSpec.constructFromObject(instance);
                        return;
                    } catch(err) {
                        throw new Error("Failed to construct PgSlotSpec using discriminator value 'postgresql': " + err);
                    }
                case 'rabbitmq':
                    try {
                        RabbitmqSlotSpec.validateJSON(instance);
                        this.actualInstance = RabbitmqSlotSpec.constructFromObject(instance);
                        return;
                    } catch(err) {
                        throw new Error("Failed to construct RabbitmqSlotSpec using discriminator value 'rabbitmq': " + err);
                    }
                case 'redis':
                    try {
                        RedisSlotSpec.validateJSON(instance);
                        this.actualInstance = RedisSlotSpec.constructFromObject(instance);
                        return;
                    } catch(err) {
                        throw new Error("Failed to construct RedisSlotSpec using discriminator value 'redis': " + err);
                    }
                case 'redis-ns':
                    try {
                        RedisNsSlotSpec.validateJSON(instance);
                        this.actualInstance = RedisNsSlotSpec.constructFromObject(instance);
                        return;
                    } catch(err) {
                        throw new Error("Failed to construct RedisNsSlotSpec using discriminator value 'redis-ns': " + err);
                    }
                case 'redis-pinned':
                    try {
                        RedisPinnedSlotSpec.validateJSON(instance);
                        this.actualInstance = RedisPinnedSlotSpec.constructFromObject(instance);
                        return;
                    } catch(err) {
                        throw new Error("Failed to construct RedisPinnedSlotSpec using discriminator value 'redis-pinned': " + err);
                    }
                default:
                    throw new Error("Unrecognized discriminator value '" + discriminatorValue + "' constructing `SlotSpec`. Expected one of: chrome, demo, elasticsearch, hatchet, minio, mysql, postgresql, rabbitmq, redis, redis-ns, redis-pinned.");
            }
        }

        try {
            if (instance instanceof ChromeSlotSpec) {
                this.actualInstance = instance;
            } else {

                ChromeSlotSpec.validateJSON(instance);

                this.actualInstance = ChromeSlotSpec.constructFromObject(instance);
            }
            match++;
        } catch(err) {

            errorMessages.push("Failed to construct ChromeSlotSpec: " + err)
        }

        try {
            if (instance instanceof DemoSlotSpec) {
                this.actualInstance = instance;
            } else {

                DemoSlotSpec.validateJSON(instance);

                this.actualInstance = DemoSlotSpec.constructFromObject(instance);
            }
            match++;
        } catch(err) {

            errorMessages.push("Failed to construct DemoSlotSpec: " + err)
        }

        try {
            if (instance instanceof EsSlotSpec) {
                this.actualInstance = instance;
            } else {

                EsSlotSpec.validateJSON(instance);

                this.actualInstance = EsSlotSpec.constructFromObject(instance);
            }
            match++;
        } catch(err) {

            errorMessages.push("Failed to construct EsSlotSpec: " + err)
        }

        try {
            if (instance instanceof HatchetSlotSpec) {
                this.actualInstance = instance;
            } else {

                HatchetSlotSpec.validateJSON(instance);

                this.actualInstance = HatchetSlotSpec.constructFromObject(instance);
            }
            match++;
        } catch(err) {

            errorMessages.push("Failed to construct HatchetSlotSpec: " + err)
        }

        try {
            if (instance instanceof MinioSlotSpec) {
                this.actualInstance = instance;
            } else {

                MinioSlotSpec.validateJSON(instance);

                this.actualInstance = MinioSlotSpec.constructFromObject(instance);
            }
            match++;
        } catch(err) {

            errorMessages.push("Failed to construct MinioSlotSpec: " + err)
        }

        try {
            if (instance instanceof MysqlSlotSpec) {
                this.actualInstance = instance;
            } else {

                MysqlSlotSpec.validateJSON(instance);

                this.actualInstance = MysqlSlotSpec.constructFromObject(instance);
            }
            match++;
        } catch(err) {

            errorMessages.push("Failed to construct MysqlSlotSpec: " + err)
        }

        try {
            if (instance instanceof PgSlotSpec) {
                this.actualInstance = instance;
            } else {

                PgSlotSpec.validateJSON(instance);

                this.actualInstance = PgSlotSpec.constructFromObject(instance);
            }
            match++;
        } catch(err) {

            errorMessages.push("Failed to construct PgSlotSpec: " + err)
        }

        try {
            if (instance instanceof RabbitmqSlotSpec) {
                this.actualInstance = instance;
            } else {

                RabbitmqSlotSpec.validateJSON(instance);

                this.actualInstance = RabbitmqSlotSpec.constructFromObject(instance);
            }
            match++;
        } catch(err) {

            errorMessages.push("Failed to construct RabbitmqSlotSpec: " + err)
        }

        try {
            if (instance instanceof RedisSlotSpec) {
                this.actualInstance = instance;
            } else {

                RedisSlotSpec.validateJSON(instance);

                this.actualInstance = RedisSlotSpec.constructFromObject(instance);
            }
            match++;
        } catch(err) {

            errorMessages.push("Failed to construct RedisSlotSpec: " + err)
        }

        try {
            if (instance instanceof RedisNsSlotSpec) {
                this.actualInstance = instance;
            } else {

                RedisNsSlotSpec.validateJSON(instance);

                this.actualInstance = RedisNsSlotSpec.constructFromObject(instance);
            }
            match++;
        } catch(err) {

            errorMessages.push("Failed to construct RedisNsSlotSpec: " + err)
        }

        try {
            if (instance instanceof RedisPinnedSlotSpec) {
                this.actualInstance = instance;
            } else {

                RedisPinnedSlotSpec.validateJSON(instance);

                this.actualInstance = RedisPinnedSlotSpec.constructFromObject(instance);
            }
            match++;
        } catch(err) {

            errorMessages.push("Failed to construct RedisPinnedSlotSpec: " + err)
        }

        if (match > 1) {
            throw new Error("Multiple matches found constructing `SlotSpec` with oneOf schemas ChromeSlotSpec, DemoSlotSpec, EsSlotSpec, HatchetSlotSpec, MinioSlotSpec, MysqlSlotSpec, PgSlotSpec, RabbitmqSlotSpec, RedisNsSlotSpec, RedisPinnedSlotSpec, RedisSlotSpec. Input: " + JSON.stringify(instance));
        } else if (match === 0) {
            this.actualInstance = null;
            throw new Error("No match found constructing `SlotSpec` with oneOf schemas ChromeSlotSpec, DemoSlotSpec, EsSlotSpec, HatchetSlotSpec, MinioSlotSpec, MysqlSlotSpec, PgSlotSpec, RabbitmqSlotSpec, RedisNsSlotSpec, RedisPinnedSlotSpec, RedisSlotSpec. Details: " +
                            errorMessages.join(", "));
        } else {

        }
    }

    static constructFromObject(data, obj) {
        return new SlotSpec(data);
    }

    getActualInstance() {
        return this.actualInstance;
    }

    setActualInstance(obj) {
       this.actualInstance = SlotSpec.constructFromObject(obj).getActualInstance();
    }

    toJSON = function(){
        return this.getActualInstance();
    }

    static fromJSON = function(json_string){
        return SlotSpec.constructFromObject(JSON.parse(json_string));
    }
}

SlotSpec.prototype['callerApp'] = undefined;

SlotSpec.prototype['callerRun'] = undefined;

SlotSpec.prototype['category'] = 'redis-pinned';

SlotSpec.prototype['pool'] = undefined;

SlotSpec.prototype['precreateResource'] = undefined;

SlotSpec.prototype['proxyPort'] = undefined;

SlotSpec.prototype['requestedCredentials'] = undefined;

SlotSpec.prototype['timeoutSeconds'] = undefined;

SlotSpec.prototype['version'] = undefined;

SlotSpec.prototype['label'] = undefined;

SlotSpec.prototype['seed'] = undefined;

SlotSpec.prototype['indexConfig'] = undefined;

SlotSpec.prototype['indexSuffix'] = undefined;

SlotSpec.prototype['templates'] = undefined;

SlotSpec.prototype['bucket'] = undefined;

SlotSpec.prototype['createSchemaPrivilege'] = undefined;

SlotSpec.prototype['databaseName'] = undefined;

SlotSpec.prototype['schemaSuffix'] = undefined;

SlotSpec.prototype['vhostName'] = undefined;

SlotSpec.OneOf = ["ChromeSlotSpec", "DemoSlotSpec", "EsSlotSpec", "HatchetSlotSpec", "MinioSlotSpec", "MysqlSlotSpec", "PgSlotSpec", "RabbitmqSlotSpec", "RedisNsSlotSpec", "RedisPinnedSlotSpec", "RedisSlotSpec"];

export default SlotSpec;
