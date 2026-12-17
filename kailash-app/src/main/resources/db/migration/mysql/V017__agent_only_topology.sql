DELETE FROM ka_instance WHERE origin = 'LOCAL';

ALTER TABLE ka_instance DROP COLUMN origin;
ALTER TABLE ka_instance MODIFY agent_id VARCHAR(64) NOT NULL;
ALTER TABLE ka_instance ADD COLUMN supported_versions TEXT NULL;
