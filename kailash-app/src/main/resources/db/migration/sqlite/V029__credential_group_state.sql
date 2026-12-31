-- Copyright (c) 2026 Yiting Qiang
-- SPDX-License-Identifier: BUSL-1.1
ALTER TABLE ka_credential_group
  ADD COLUMN state VARCHAR(16) NOT NULL DEFAULT 'PENDING';

ALTER TABLE ka_slot
  ADD COLUMN credential_group_id BIGINT REFERENCES ka_credential_group(id) ON DELETE RESTRICT;

ALTER TABLE ka_slot
  ADD COLUMN credential_group_left_at TIMESTAMP;

CREATE INDEX idx_ka_slot_credential_group_id ON ka_slot(credential_group_id);
