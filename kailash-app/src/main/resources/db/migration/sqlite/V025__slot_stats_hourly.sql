CREATE TABLE ka_slot_stats_hourly (
  id                 INTEGER      PRIMARY KEY AUTOINCREMENT,
  hour_bucket        TIMESTAMP    NOT NULL,
  owner              VARCHAR(64),
  tenant_id          VARCHAR(64),
  agent_id           VARCHAR(64),
  category           VARCHAR(64),
  slot_count         BIGINT,
  sample_count       BIGINT,
  doc_count_last_sum BIGINT,
  doc_count_max      BIGINT
);
CREATE INDEX idx_ka_stats_hourly_owner_hour ON ka_slot_stats_hourly(owner, hour_bucket);
CREATE INDEX idx_ka_stats_hourly_hour ON ka_slot_stats_hourly(hour_bucket);

CREATE TABLE ka_slot_stats_rollup_state (
  id                  INTEGER   PRIMARY KEY,
  last_attempted_hour TIMESTAMP NOT NULL
);
