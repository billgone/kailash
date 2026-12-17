ALTER TABLE ka_snapshot ADD COLUMN owner VARCHAR(64) NULL;
ALTER TABLE ka_snapshot ADD COLUMN category VARCHAR(64) NULL;
ALTER TABLE ka_snapshot ADD COLUMN size_bytes BIGINT NULL;
UPDATE ka_snapshot s
   JOIN ka_slot k ON k.slot_id = s.slot_id
   SET s.owner = k.owner, s.category = k.category;
CREATE INDEX idx_ka_snapshot_owner ON ka_snapshot (owner);
