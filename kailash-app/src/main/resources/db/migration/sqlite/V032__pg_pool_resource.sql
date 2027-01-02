CREATE TABLE ka_pg_pool_resource (
  id                       VARCHAR(64)   NOT NULL PRIMARY KEY,
  instance_name            VARCHAR(64)   NOT NULL,
  schema_suffix            VARCHAR(64)   NOT NULL,
  create_schema_privilege  BOOLEAN       NOT NULL DEFAULT FALSE,
  state                    VARCHAR(16)   NOT NULL,
  generation               BIGINT        NOT NULL DEFAULT 0,
  schema_name              VARCHAR(63)   NULL,
  role_name                VARCHAR(63)   NULL,
  password                 VARCHAR(1536) NULL,
  connection_json          TEXT          NULL,
  prepare_endpoint         VARCHAR(1024) NULL,
  prepare_pool_endpoint    VARCHAR(1024) NULL,
  next_schema_name         VARCHAR(63)   NULL,
  next_role_name           VARCHAR(63)   NULL,
  next_password            VARCHAR(1536) NULL,
  current_attempt          INTEGER       NOT NULL DEFAULT 0,
  disable_pending          BOOLEAN       NOT NULL DEFAULT FALSE,
  attempt_started_at       TIMESTAMP     NULL,
  next_retry_at            TIMESTAMP     NULL,
  last_error               TEXT          NULL,
  error_since              TIMESTAMP     NULL,
  consecutive_failures    INTEGER       NOT NULL DEFAULT 0,
  unrecoverable_notified   BOOLEAN       NOT NULL DEFAULT FALSE,
  released_at              TIMESTAMP     NULL,
  discarded_at             TIMESTAMP     NULL,
  cleanup_confirmed_at     TIMESTAMP     NULL,
  last_used_at             TIMESTAMP     NULL,
  created_at               TIMESTAMP     NOT NULL,
  updated_at               TIMESTAMP     NOT NULL,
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

ALTER TABLE ka_slot ADD COLUMN pool_resource_id VARCHAR(64);
ALTER TABLE ka_slot ADD COLUMN pool_resource_generation BIGINT;
ALTER TABLE ka_slot ADD COLUMN pool_prepare_endpoint VARCHAR(1024);
ALTER TABLE ka_slot ADD COLUMN pool_prepare_pool_endpoint VARCHAR(1024);
