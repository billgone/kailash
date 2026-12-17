CREATE TABLE ka_credential_group_new (
  id            INTEGER      PRIMARY KEY AUTOINCREMENT,
  category      VARCHAR(64)  NOT NULL,
  instance_name VARCHAR(64)  NOT NULL,
  tenant_id     VARCHAR(64),
  username      VARCHAR(255) NOT NULL,
  password      VARCHAR(255) NOT NULL,
  slot_count    INTEGER      NOT NULL,
  group_hex     VARCHAR(16),
  CONSTRAINT uk_ka_credential_group_cat_inst_tenant_user
    UNIQUE (category, instance_name, tenant_id, username)
);

INSERT INTO ka_credential_group_new (
  id, category, instance_name, tenant_id, username, password, slot_count, group_hex)
SELECT
  id, category, instance_name, NULL, username, password, slot_count, group_hex
FROM ka_credential_group;

DROP TABLE ka_credential_group;
ALTER TABLE ka_credential_group_new RENAME TO ka_credential_group;
