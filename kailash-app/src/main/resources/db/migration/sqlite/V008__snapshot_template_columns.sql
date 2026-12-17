ALTER TABLE ka_snapshot ADD COLUMN owner VARCHAR(21);
ALTER TABLE ka_snapshot ADD COLUMN category VARCHAR(64);
ALTER TABLE ka_snapshot ADD COLUMN size_bytes BIGINT;
UPDATE ka_snapshot
   SET owner = (SELECT s.owner FROM ka_slot s WHERE s.slot_id = ka_snapshot.slot_id),
       category = (SELECT s.category FROM ka_slot s WHERE s.slot_id = ka_snapshot.slot_id)
 WHERE EXISTS (SELECT 1 FROM ka_slot s WHERE s.slot_id = ka_snapshot.slot_id);
CREATE INDEX idx_ka_snapshot_owner ON ka_snapshot (owner);
