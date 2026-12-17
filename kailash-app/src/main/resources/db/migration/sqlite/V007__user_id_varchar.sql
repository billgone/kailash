CREATE TABLE ka_user_id_map (
  old_id VARCHAR(21) NOT NULL,
  new_id VARCHAR(21) NOT NULL,
  PRIMARY KEY (old_id)
);
INSERT INTO ka_user_id_map (old_id, new_id)
SELECT CAST(id AS TEXT), substr(hex(randomblob(16)), 1, 21) FROM ka_user;

CREATE TABLE ka_user_new (
  id            VARCHAR(21)  PRIMARY KEY,
  username      VARCHAR(64)  NOT NULL,
  nick_name     VARCHAR(64)  NOT NULL,
  password_hash VARCHAR(100) NOT NULL,
  role          VARCHAR(16)  NOT NULL,
  created_at    TIMESTAMP    NOT NULL,
  updated_at    TIMESTAMP    NOT NULL,
  CONSTRAINT uk_ka_user_username UNIQUE (username),
  CONSTRAINT uk_ka_user_nick_name UNIQUE (nick_name)
);
INSERT INTO ka_user_new (id, username, nick_name, password_hash, role, created_at, updated_at)
SELECT m.new_id, u.username, u.nick_name, u.password_hash, u.role, u.created_at, u.updated_at
FROM ka_user u JOIN ka_user_id_map m ON CAST(u.id AS TEXT) = m.old_id;

CREATE TABLE ka_token_new (
  token_hash   VARCHAR(64) PRIMARY KEY,
  user_id      VARCHAR(21) NOT NULL,
  created_at   TIMESTAMP   NOT NULL,
  expires_at   TIMESTAMP   NOT NULL,
  revoked_at   TIMESTAMP
);
INSERT INTO ka_token_new (token_hash, user_id, created_at, expires_at, revoked_at)
SELECT t.token_hash, m.new_id, t.created_at, t.expires_at, t.revoked_at
FROM ka_token t JOIN ka_user_id_map m ON CAST(t.user_id AS TEXT) = m.old_id;

CREATE TABLE ka_slot_new (
  id            INTEGER       PRIMARY KEY AUTOINCREMENT,
  slot_id       VARCHAR(64)   NOT NULL,
  category      VARCHAR(64)   NOT NULL,
  caller_app    VARCHAR(64)   NOT NULL,
  caller_run    VARCHAR(64)   NOT NULL,
  resource_name VARCHAR(255)  NOT NULL,
  endpoint      VARCHAR(1024),
  credentials_username VARCHAR(255),
  credentials_password VARCHAR(255),
  credentials_token    VARCHAR(1024),
  status        VARCHAR(16)   NOT NULL,
  state_changed_at TIMESTAMP    NOT NULL,
  prev_status      VARCHAR(16),
  owner         VARCHAR(21),
  created_at    TIMESTAMP     NOT NULL,
  expires_at    TIMESTAMP     NOT NULL,
  spec          TEXT,
  management_url VARCHAR(1024),
  channel_prefix VARCHAR(64),
  instance_name VARCHAR(64),
  CONSTRAINT uk_ka_slot_slot_id UNIQUE (slot_id)
);
INSERT INTO ka_slot_new (
  id, slot_id, category, caller_app, caller_run, resource_name, endpoint,
  credentials_username, credentials_password, credentials_token, status,
  state_changed_at, prev_status, owner, created_at, expires_at, spec,
  management_url, channel_prefix, instance_name)
SELECT
  s.id, s.slot_id, s.category, s.caller_app, s.caller_run, s.resource_name, s.endpoint,
  s.credentials_username, s.credentials_password, s.credentials_token, s.status,
  s.state_changed_at, s.prev_status, COALESCE(m.new_id, CAST(s.owner AS TEXT)),
  s.created_at, s.expires_at, s.spec, s.management_url, s.channel_prefix, s.instance_name
FROM ka_slot s LEFT JOIN ka_user_id_map m ON CAST(s.owner AS TEXT) = m.old_id;

DROP TABLE ka_user;
ALTER TABLE ka_user_new RENAME TO ka_user;
DROP TABLE ka_token;
ALTER TABLE ka_token_new RENAME TO ka_token;
DROP TABLE ka_slot;
ALTER TABLE ka_slot_new RENAME TO ka_slot;
CREATE INDEX idx_ka_token_user ON ka_token(user_id);
CREATE INDEX idx_ka_slot_category ON ka_slot(category);
CREATE INDEX idx_ka_slot_expires_at ON ka_slot(expires_at);
DROP TABLE ka_user_id_map;
