ALTER TABLE ka_slot ADD COLUMN idempotency_key VARCHAR(128);
CREATE UNIQUE INDEX uk_ka_slot_idempotency_key
  ON ka_slot(owner, category, idempotency_key);
