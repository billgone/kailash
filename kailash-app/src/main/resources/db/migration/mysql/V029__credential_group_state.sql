-- Copyright (c) 2026 Yiting Qiang
-- SPDX-License-Identifier: BUSL-1.1
ALTER TABLE ka_credential_group
  ADD COLUMN state VARCHAR(16) NOT NULL DEFAULT 'PENDING' AFTER group_hex;

ALTER TABLE ka_slot
  ADD COLUMN credential_group_id BIGINT AFTER bound_snapshot_id;

ALTER TABLE ka_slot
  ADD COLUMN credential_group_left_at DATETIME(6) AFTER credential_group_id;

CREATE INDEX idx_ka_slot_credential_group_id ON ka_slot(credential_group_id);

ALTER TABLE ka_slot
  ADD CONSTRAINT fk_ka_slot_credential_group
    FOREIGN KEY (credential_group_id) REFERENCES ka_credential_group(id) ON DELETE RESTRICT;
