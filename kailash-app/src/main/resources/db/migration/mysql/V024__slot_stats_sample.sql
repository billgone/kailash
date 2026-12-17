CREATE TABLE ka_slot_stats_sample (
  id         BIGINT       NOT NULL AUTO_INCREMENT,
  slot_id    VARCHAR(64)  NOT NULL,
  category   VARCHAR(64)  NULL,
  owner      VARCHAR(64)  NULL,
  tenant_id  VARCHAR(64)  NULL,
  agent_id   VARCHAR(64)  NULL,
  sampled_at DATETIME(6) NOT NULL,
  doc_count  BIGINT       NULL,
  size_bytes VARCHAR(64)  NULL,
  extra_json TEXT         NULL,
  PRIMARY KEY (id)
);
CREATE INDEX idx_ka_stats_sample_slot_time ON ka_slot_stats_sample(slot_id, sampled_at);
CREATE INDEX idx_ka_stats_sample_time ON ka_slot_stats_sample(sampled_at);
CREATE INDEX idx_ka_stats_sample_owner_time ON ka_slot_stats_sample(owner, sampled_at);
