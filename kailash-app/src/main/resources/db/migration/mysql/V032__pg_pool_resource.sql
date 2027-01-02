CREATE TABLE ka_pg_pool_resource (
  id                       VARCHAR(64)   NOT NULL,
  instance_name            VARCHAR(64)   NOT NULL,
  schema_suffix            VARCHAR(64)   CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
  create_schema_privilege  BIT(1)        NOT NULL DEFAULT 0,
  state                    VARCHAR(16)   NOT NULL,
  generation               BIGINT        NOT NULL DEFAULT 0,
  schema_name              VARCHAR(63)   CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL,
  role_name                VARCHAR(63)   CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL,
  password                 VARCHAR(1536) NULL,
  connection_json          LONGTEXT      NULL,
  prepare_endpoint         VARCHAR(1024) NULL,
  prepare_pool_endpoint    VARCHAR(1024) NULL,
  next_schema_name         VARCHAR(63)   CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL,
  next_role_name           VARCHAR(63)   CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL,
  next_password            VARCHAR(1536) NULL,
  current_attempt          INT           NOT NULL DEFAULT 0,
  disable_pending          BIT(1)        NOT NULL DEFAULT 0,
  attempt_started_at       DATETIME(6)   NULL,
  next_retry_at            DATETIME(6)   NULL,
  last_error               TEXT          NULL,
  error_since              DATETIME(6)   NULL,
  consecutive_failures    INT           NOT NULL DEFAULT 0,
  unrecoverable_notified   BIT(1)        NOT NULL DEFAULT 0,
  released_at              DATETIME(6)   NULL,
  discarded_at             DATETIME(6)   NULL,
  cleanup_confirmed_at     DATETIME(6)   NULL,
  last_used_at             DATETIME(6)   NULL,
  created_at               DATETIME(6)   NOT NULL,
  updated_at               DATETIME(6)   NOT NULL,
  PRIMARY KEY (id),
  CONSTRAINT uk_ka_pg_pool_resource_schema UNIQUE (instance_name, schema_name),
  CONSTRAINT uk_ka_pg_pool_resource_role UNIQUE (instance_name, role_name),
  CONSTRAINT uk_ka_pg_pool_resource_next_schema UNIQUE (instance_name, next_schema_name),
  CONSTRAINT uk_ka_pg_pool_resource_next_role UNIQUE (instance_name, next_role_name)
);
CREATE INDEX idx_ka_pg_pool_resource_claim
  ON ka_pg_pool_resource(instance_name, schema_suffix, create_schema_privilege, state, id);
CREATE INDEX idx_ka_pg_pool_resource_worker
  ON ka_pg_pool_resource(state, next_retry_at, attempt_started_at);
CREATE INDEX idx_ka_pg_pool_resource_capacity
  ON ka_pg_pool_resource(instance_name, state);

ALTER TABLE ka_slot ADD COLUMN pool_resource_id VARCHAR(64) NULL;
ALTER TABLE ka_slot ADD COLUMN pool_resource_generation BIGINT NULL;
ALTER TABLE ka_slot ADD COLUMN pool_prepare_endpoint VARCHAR(1024) NULL;
ALTER TABLE ka_slot ADD COLUMN pool_prepare_pool_endpoint VARCHAR(1024) NULL;
