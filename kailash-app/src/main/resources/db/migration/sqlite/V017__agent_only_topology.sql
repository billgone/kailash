DELETE FROM ka_instance WHERE origin = 'LOCAL';

CREATE TABLE ka_instance_new (
  id             INTEGER      PRIMARY KEY AUTOINCREMENT,
  category       VARCHAR(64)  NOT NULL,
  name           VARCHAR(64)  NOT NULL,
  version        VARCHAR(32),
  endpoint       VARCHAR(1024) NOT NULL,
  management_url VARCHAR(1024),
  admin_username VARCHAR(255),
  admin_password VARCHAR(255),
  admin_token    VARCHAR(255),
  attributes     TEXT,
  registered_at  TIMESTAMP    NOT NULL,
  capacity       INTEGER      NOT NULL,
  healthy        BOOLEAN      NOT NULL DEFAULT 1,
  last_probe_at  TIMESTAMP,
  last_probe_detail  VARCHAR(256),
  probe_failures INTEGER      NOT NULL DEFAULT 0,
  agent_id       VARCHAR(64)  NOT NULL,
  tenant_id      VARCHAR(64),
  site           VARCHAR(64),
  supported_versions TEXT,
  CONSTRAINT uk_ka_instance_category_name UNIQUE (category, name)
);

INSERT INTO ka_instance_new (
  id, category, name, version, endpoint, management_url,
  admin_username, admin_password, admin_token, attributes,
  registered_at, capacity, healthy, last_probe_at, last_probe_detail, probe_failures,
  agent_id, tenant_id, site)
SELECT
  id, category, name, version, endpoint, management_url,
  admin_username, admin_password, admin_token, attributes,
  registered_at, capacity, healthy, last_probe_at, last_probe_detail, probe_failures,
  agent_id, tenant_id, site
FROM ka_instance;

DROP TABLE ka_instance;
ALTER TABLE ka_instance_new RENAME TO ka_instance;
