ALTER TABLE ka_credential_group
  ADD COLUMN tenant_id VARCHAR(64) AFTER instance_name;

ALTER TABLE ka_credential_group
  DROP INDEX uk_ka_credential_group_category_instance_username;

ALTER TABLE ka_credential_group
  ADD CONSTRAINT uk_ka_credential_group_cat_inst_tenant_user
    UNIQUE (category, instance_name, tenant_id, username);
