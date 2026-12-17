ALTER TABLE ka_instance ADD COLUMN origin VARCHAR(16) NOT NULL DEFAULT 'LOCAL';
ALTER TABLE ka_instance ADD COLUMN agent_id VARCHAR(64) NULL;
ALTER TABLE ka_snapshot ADD COLUMN agent_id VARCHAR(64) NULL;

CREATE TABLE ka_agent (
  agent_id VARCHAR(64) NOT NULL,
  last_heartbeat_at DATETIME(6) NOT NULL,
  registered_at DATETIME(6) NOT NULL,
  PRIMARY KEY (agent_id)
);

CREATE TABLE ka_operation (
  id VARCHAR(32) NOT NULL,
  slot_id VARCHAR(32) NOT NULL,
  op VARCHAR(16) NOT NULL,
  agent_id VARCHAR(64) NOT NULL,
  instance_name VARCHAR(64) NOT NULL,
  payload TEXT NOT NULL,
  status VARCHAR(16) NOT NULL,
  result TEXT NULL,
  created_at DATETIME(6) NOT NULL,
  dispatched_at DATETIME(6) NULL,
  finished_at DATETIME(6) NULL,
  PRIMARY KEY (id),
  INDEX idx_ka_operation_agent_status (agent_id, status, created_at),
  INDEX idx_ka_operation_slot (slot_id)
);
