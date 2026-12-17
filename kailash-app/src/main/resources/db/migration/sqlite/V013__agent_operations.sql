ALTER TABLE ka_instance ADD COLUMN origin VARCHAR(16) NOT NULL DEFAULT 'LOCAL';
ALTER TABLE ka_instance ADD COLUMN agent_id VARCHAR(64);
ALTER TABLE ka_snapshot ADD COLUMN agent_id VARCHAR(64);

CREATE TABLE ka_agent (
  agent_id VARCHAR(64) PRIMARY KEY,
  last_heartbeat_at TIMESTAMP NOT NULL,
  registered_at TIMESTAMP NOT NULL
);

CREATE TABLE ka_operation (
  id VARCHAR(32) PRIMARY KEY,
  slot_id VARCHAR(32) NOT NULL,
  op VARCHAR(16) NOT NULL,
  agent_id VARCHAR(64) NOT NULL,
  instance_name VARCHAR(64) NOT NULL,
  payload TEXT NOT NULL,
  status VARCHAR(16) NOT NULL,
  result TEXT,
  created_at TIMESTAMP NOT NULL,
  dispatched_at TIMESTAMP,
  finished_at TIMESTAMP
);
CREATE INDEX idx_ka_operation_agent_status ON ka_operation(agent_id, status, created_at);
CREATE INDEX idx_ka_operation_slot ON ka_operation(slot_id);
