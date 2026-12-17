CREATE TABLE ka_instance (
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
  CONSTRAINT uk_ka_instance_category_name UNIQUE (category, name)
);
