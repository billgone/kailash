CREATE TABLE ka_slot (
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
  owner         BIGINT,
  created_at    TIMESTAMP     NOT NULL,
  expires_at    TIMESTAMP     NOT NULL,
  spec          TEXT,
  management_url VARCHAR(1024),
  channel_prefix VARCHAR(64),
  instance_name VARCHAR(64),
  CONSTRAINT uk_ka_slot_slot_id UNIQUE (slot_id)
);
CREATE INDEX idx_ka_slot_category ON ka_slot(category);
CREATE INDEX idx_ka_slot_expires_at ON ka_slot(expires_at);
CREATE TABLE ka_snapshot (
  id           INTEGER      PRIMARY KEY AUTOINCREMENT,
  snapshot_id  VARCHAR(64)  NOT NULL,
  slot_id      VARCHAR(64)  NOT NULL,
  snapshot_ref TEXT,
  created_at   TIMESTAMP    NOT NULL,
  CONSTRAINT uk_ka_snapshot_snapshot_id UNIQUE (snapshot_id)
);
CREATE INDEX idx_ka_snapshot_slot_id ON ka_snapshot(slot_id);
