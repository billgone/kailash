CREATE TABLE ka_credential_group (
  id            INTEGER      PRIMARY KEY AUTOINCREMENT,
  category      VARCHAR(64)  NOT NULL,
  instance_name VARCHAR(64)  NOT NULL,
  username      VARCHAR(255) NOT NULL,
  password      VARCHAR(255) NOT NULL,
  slot_count    INTEGER      NOT NULL,
  CONSTRAINT uk_ka_credential_group_category_instance_username
    UNIQUE (category, instance_name, username)
);
