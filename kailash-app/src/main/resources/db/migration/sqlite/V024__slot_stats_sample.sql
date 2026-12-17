CREATE TABLE ka_slot_stats_sample (
  id         INTEGER      PRIMARY KEY AUTOINCREMENT,
  slot_id    VARCHAR(64)  NOT NULL,
  category   VARCHAR(64),
  owner      VARCHAR(64),
  tenant_id  VARCHAR(64),
  agent_id   VARCHAR(64),
  sampled_at TIMESTAMP    NOT NULL,
  doc_count  BIGINT,
  size_bytes VARCHAR(64),
  extra_json TEXT
);
CREATE INDEX idx_ka_stats_sample_slot_time ON ka_slot_stats_sample(slot_id, sampled_at);
CREATE INDEX idx_ka_stats_sample_time ON ka_slot_stats_sample(sampled_at);
CREATE INDEX idx_ka_stats_sample_owner_time ON ka_slot_stats_sample(owner, sampled_at);
