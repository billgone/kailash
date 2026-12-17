CREATE TABLE ka_slot_stats_hourly (
  id                 BIGINT       NOT NULL AUTO_INCREMENT,
  hour_bucket        DATETIME(6)  NOT NULL,
  owner              VARCHAR(64)  NULL,
  tenant_id          VARCHAR(64)  NULL,
  agent_id           VARCHAR(64)  NULL,
  category           VARCHAR(64)  NULL,
  slot_count         BIGINT       NULL,
  sample_count       BIGINT       NULL,
  doc_count_last_sum BIGINT       NULL,
  doc_count_max      BIGINT       NULL,
  PRIMARY KEY (id)
);
CREATE INDEX idx_ka_stats_hourly_owner_hour ON ka_slot_stats_hourly(owner, hour_bucket);
CREATE INDEX idx_ka_stats_hourly_hour ON ka_slot_stats_hourly(hour_bucket);

CREATE TABLE ka_slot_stats_rollup_state (
  id                  BIGINT      NOT NULL,
  last_attempted_hour DATETIME(6) NOT NULL,
  PRIMARY KEY (id)
);
