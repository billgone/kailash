CREATE TABLE ka_audit_event (
  id               INTEGER      PRIMARY KEY AUTOINCREMENT,
  event_type       VARCHAR(32)  NOT NULL,
  occurred_at      TIMESTAMP    NOT NULL,
  outcome          VARCHAR(16)  NOT NULL,
  slot_id          VARCHAR(64),
  category         VARCHAR(64),
  caller_app       VARCHAR(64),
  caller_run       VARCHAR(64),
  operator         VARCHAR(255) NOT NULL,
  trigger_source   VARCHAR(16)  NOT NULL,
  failure_reason   TEXT,
  duration_ms      BIGINT,
  resource_name    VARCHAR(255),
  snapshot_id      VARCHAR(64),
  slot_lifetime_ms BIGINT,
  detail_json      TEXT,
  client_ip        VARCHAR(45)
);
CREATE INDEX idx_ka_audit_slot ON ka_audit_event(slot_id);
CREATE INDEX idx_ka_audit_caller ON ka_audit_event(caller_app, caller_run);
CREATE INDEX idx_ka_audit_category_time ON ka_audit_event(category, occurred_at);
CREATE INDEX idx_ka_audit_occurred_at ON ka_audit_event(occurred_at);
