ALTER TABLE ka_slot ADD COLUMN idempotency_key VARCHAR(128)
  CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL;
ALTER TABLE ka_slot ADD CONSTRAINT uk_ka_slot_idempotency_key
  UNIQUE (owner, category, idempotency_key);
