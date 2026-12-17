CREATE TABLE ka_instance (
  id             BIGINT       NOT NULL AUTO_INCREMENT,
  category       VARCHAR(64)  NOT NULL,
  name           VARCHAR(64)  NOT NULL,
  version        VARCHAR(32)  NULL,
  endpoint       VARCHAR(1024) NOT NULL,
  management_url VARCHAR(1024) NULL,
  admin_username VARCHAR(255) NULL,
  admin_password VARCHAR(255) NULL,
  admin_token    VARCHAR(255) NULL,
  attributes     TEXT         NULL,
  registered_at  DATETIME(6)  NOT NULL,
  capacity       INT          NOT NULL,
  healthy        BIT(1)       NOT NULL DEFAULT 1,
  last_probe_at      DATETIME(6)  NULL,
  last_probe_detail  VARCHAR(256) NULL,
  PRIMARY KEY (id),
  CONSTRAINT uk_ka_instance_category_name UNIQUE (category, name)
);
